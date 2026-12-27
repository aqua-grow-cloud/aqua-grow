package com.aquagrow.warehouse.service;

import com.aquagrow.warehouse.config.ClockConfig;
import com.aquagrow.warehouse.dto.AccessApproval;
import com.aquagrow.warehouse.dto.AccessRequest;
import com.aquagrow.warehouse.exception.BusinessException;
import com.aquagrow.warehouse.model.AccessStatus;
import com.aquagrow.warehouse.model.FeedAccess;
import com.aquagrow.warehouse.security.Caller;
import com.aquagrow.warehouse.security.CallerContext;
import com.aquagrow.warehouse.security.OperatorScope;
import com.aquagrow.warehouse.security.TenantIsolationException;
import com.aquagrow.warehouse.support.PostgresTest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDate;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@PostgresTest
@Import({AccessService.class, LateEntry.class, CompanyService.class, ClockConfig.class})
class AccessServiceTest {

    private static final Caller OPERATOR = new Caller("operator", "operator", "Warehouse", true, false);
    /** The company c1 itself, and one of its branches. */
    private static final Caller C1 = new Caller("c1", "c1", "Blue Farm", false, false);
    private static final Caller C1_BRANCH = new Caller("c1-north", "c1", "Blue Farm", false, false);
    private static final Caller C2 = new Caller("c2", "c2", "Green Farm", false, false);

    @Autowired AccessService service;
    @Autowired CompanyService companies;
    @Autowired PlatformTransactionManager transactionManager;
    @Autowired JdbcTemplate jdbc;

    private LocalDate today;

    @BeforeEach
    void enrolCompanies() {
        clear();
        today = service.today();
        signInAs(OPERATOR);
        OperatorScope.call(() -> companies.enrol("c1", "Blue Farm"));
        OperatorScope.call(() -> companies.enrol("c2", "Green Farm"));
        signInAs(C1);
    }

    @AfterEach
    void signOut() {
        CallerContext.clear();
        clear();
    }

    private void clear() {
        jdbc.update("delete from warehouse.feed_access_changes");
        jdbc.update("delete from warehouse.feed_access");
        jdbc.update("delete from warehouse.companies");
    }

    private static void signInAs(Caller caller) {
        CallerContext.set(caller);
    }

    private static <T> T as(Caller caller, Supplier<T> work) {
        Caller before = CallerContext.get();
        CallerContext.set(caller);
        try {
            return caller.operator() ? OperatorScope.call(work) : work.get();
        } finally {
            CallerContext.set(before);
        }
    }

    private AccessRequest request(String batchId) {
        return new AccessRequest(batchId, "Batch " + batchId, List.of("Pond A", "Pond B"),
                List.of("Grower 3mm", "Starter 1mm"), new BigDecimal("120"), today, today.plusDays(30));
    }

    private AccessApproval approval() {
        return new AccessApproval(List.of("Grower 3mm", "Starter 1mm"), new BigDecimal("120"), today,
                today.plusDays(30));
    }

    private FeedAccess pending(String batchId) {
        return service.request(request(batchId));
    }

    private FeedAccess approved(String batchId) {
        FeedAccess access = pending(batchId);
        return as(OPERATOR, () -> service.approve(access.getId(), approval()));
    }

    private String status(FeedAccess access) {
        return jdbc.queryForObject("select status from warehouse.feed_access where id = ?", String.class,
                access.getId());
    }

    @Test
    void aCollectedTokenReplacesTheLastAndStopsWorkingWhenRevoked() {
        FeedAccess a = approved("batch-1");
        String t1 = service.collectToken(a.getId());
        String t2 = service.collectToken(a.getId());

        assertThatThrownBy(() -> service.requireUsable(a.getId(), t1)).hasMessageContaining("not valid");
        assertThat(service.requireUsable(a.getId(), t2).getId()).isEqualTo(a.getId());

        as(OPERATOR, () -> service.revoke(a.getId()));

        assertThatThrownBy(() -> service.requireUsable(a.getId(), t2)).hasMessageContaining("revoked");
    }

    @Test
    void onlyTheHashOfTheTokenIsStored() throws Exception {
        FeedAccess a = approved("batch-1");

        String token = service.collectToken(a.getId());

        assertThat(token).matches("[A-Za-z0-9_-]{43}");
        String stored = jdbc.queryForObject("select token_hash from warehouse.feed_access where id = ?",
                String.class, a.getId());
        assertThat(stored).isEqualTo(HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.US_ASCII))));
        assertThat(jdbc.queryForObject("select count(*) from warehouse.feed_access where row(feed_access.*)::text "
                + "like ?", Integer.class, "%" + token + "%")).isZero();
    }

    @Test
    void aRequestIsAPendingRecordOfTheCompanyThatRemembersTheAccount() {
        signInAs(C1_BRANCH);

        FeedAccess access = service.request(new AccessRequest(" batch-1 ", " Batch 1 ", List.of(" Pond A "),
                List.of(" Grower 3mm ", "grower 3MM", "Starter"), new BigDecimal("80.5"), today,
                today.plusDays(7)));

        assertThat(access.getTenantId()).isEqualTo("c1");
        assertThat(access.getAccountId()).isEqualTo("c1-north");
        assertThat(access.getStatus()).isEqualTo(AccessStatus.PENDING);
        assertThat(access.getBatchId()).isEqualTo("batch-1");
        assertThat(access.getBatchName()).isEqualTo("Batch 1");
        assertThat(access.getPondNames()).containsExactly("Pond A");
        assertThat(access.getRequestedFeedTypes()).containsExactly("Grower 3mm", "Starter");
        assertThat(access.getFeedTypes()).isEmpty();
        assertThat(access.getMaxKgPerDay()).isNull();
        assertThat(status(access)).isEqualTo("PENDING");
    }

    @Test
    void aSecondOpenRequestForTheSameAccountAndBatchIsRefused() {
        pending("batch-1");
        assertThatThrownBy(() -> pending("batch-1")).isInstanceOf(BusinessException.class)
                .hasMessageContaining("already");

        FeedAccess approved = approved("batch-2");
        assertThatThrownBy(() -> pending("batch-2")).isInstanceOf(BusinessException.class);

        // Another batch, or another account of the company, may ask
        assertThat(pending("batch-3").getStatus()).isEqualTo(AccessStatus.PENDING);
        assertThat(as(C1_BRANCH, () -> pending("batch-1")).getAccountId()).isEqualTo("c1-north");

        // A final or expired access does not stand in the way
        as(OPERATOR, () -> service.revoke(approved.getId()));
        assertThat(pending("batch-2").getStatus()).isEqualTo(AccessStatus.PENDING);
        FeedAccess expiring = approved("batch-4");
        jdbc.update("update warehouse.feed_access set valid_to = ? where id = ?", today.minusDays(3),
                expiring.getId());
        assertThatThrownBy(() -> pending("batch-4")).isInstanceOf(BusinessException.class)
                .hasMessage("Extend the current access instead");
        jdbc.update("update warehouse.feed_access set valid_to = ? where id = ?", today.minusDays(4),
                expiring.getId());
        assertThat(pending("batch-4").getStatus()).isEqualTo(AccessStatus.PENDING);
    }

    @Test
    void twoConcurrentRequestsForOneBatchMakeOneAccess() {
        assertThatThrownBy(() -> whileUncommitted(C1, () -> pending("batch-1"), C1, () -> pending("batch-1")))
                .hasCauseInstanceOf(BusinessException.class);

        assertThat(jdbc.queryForObject("select count(*) from warehouse.feed_access", Integer.class)).isOne();
    }

    @Test
    void finalOrApprovedAccessCannotBeApproved() {
        FeedAccess rejected = pending("batch-1");
        as(OPERATOR, () -> service.reject(rejected.getId()));
        FeedAccess revoked = approved("batch-2");
        as(OPERATOR, () -> service.revoke(revoked.getId()));
        FeedAccess closed = approved("batch-3");
        service.close(closed.getId());
        FeedAccess approved = approved("batch-4");

        for (FeedAccess access : List.of(rejected, revoked, closed, approved)) {
            assertThatThrownBy(() -> as(OPERATOR, () -> service.approve(access.getId(), approval())))
                    .as(access.getBatchId())
                    .isInstanceOf(BusinessException.class);
        }
        assertThat(List.of(status(rejected), status(revoked), status(closed), status(approved)))
                .containsExactly("REJECTED", "REVOKED", "CLOSED", "APPROVED");
    }

    @Test
    void onlyPendingAccessCanBeRejectedAndOnlyApprovedRevoked() {
        FeedAccess approved = approved("batch-1");
        FeedAccess pending = pending("batch-2");

        assertThatThrownBy(() -> as(OPERATOR, () -> service.reject(approved.getId())))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> as(OPERATOR, () -> service.revoke(pending.getId())))
                .isInstanceOf(BusinessException.class);

        // Repeating a decision that has been made changes nothing
        as(OPERATOR, () -> service.revoke(approved.getId()));
        assertThat(as(OPERATOR, () -> service.revoke(approved.getId())).getStatus()).isEqualTo(AccessStatus.REVOKED);
        as(OPERATOR, () -> service.reject(pending.getId()));
        assertThat(as(OPERATOR, () -> service.reject(pending.getId())).getStatus()).isEqualTo(AccessStatus.REJECTED);
    }

    @Test
    void approvalCannotWidenWhatWasAsked() {
        FeedAccess access = pending("batch-1");
        List<String> asked = List.of("Grower 3mm");
        BigDecimal kg = new BigDecimal("120");

        for (AccessApproval wider : List.of(
                new AccessApproval(List.of("Grower 3mm", "Finisher"), kg, today, today.plusDays(30)),
                new AccessApproval(List.of(), kg, today, today.plusDays(30)),
                new AccessApproval(asked, new BigDecimal("120.001"), today, today.plusDays(30)),
                new AccessApproval(asked, BigDecimal.ZERO, today, today.plusDays(30)),
                new AccessApproval(asked, null, today, today.plusDays(30)),
                new AccessApproval(asked, kg, today.minusDays(1), today.plusDays(30)),
                new AccessApproval(asked, kg, today, today.plusDays(31)),
                new AccessApproval(asked, kg, today.plusDays(5), today.plusDays(4)),
                new AccessApproval(asked, kg, null, today.plusDays(30)))) {
            assertThatThrownBy(() -> as(OPERATOR, () -> service.approve(access.getId(), wider)))
                    .as(wider.toString())
                    .isInstanceOf(BusinessException.class);
        }
        assertThat(status(access)).isEqualTo("PENDING");
    }

    @Test
    void theOperatorMayApproveLessThanWasAsked() {
        FeedAccess access = pending("batch-1");

        FeedAccess approved = as(OPERATOR, () -> service.approve(access.getId(), new AccessApproval(
                List.of(" GROWER 3mm "), new BigDecimal("100"), today.plusDays(1), today.plusDays(10))));

        assertThat(approved.getStatus()).isEqualTo(AccessStatus.APPROVED);
        assertThat(approved.getFeedTypes()).containsExactly("Grower 3mm");
        assertThat(approved.getMaxKgPerDay()).isEqualByComparingTo("100");
        assertThat(approved.getValidFrom()).isEqualTo(today.plusDays(1));
        assertThat(approved.getValidTo()).isEqualTo(today.plusDays(10));
        assertThat(approved.getDecidedAt()).isNotNull();
    }

    @Test
    void anotherAccountOfTheCompanyCannotCollectUseOrCloseTheToken() {
        FeedAccess a = approved("batch-1");
        String token = service.collectToken(a.getId());

        signInAs(C1_BRANCH);
        assertThatThrownBy(() -> service.collectToken(a.getId())).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.requireUsable(a.getId(), token)).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.close(a.getId())).isInstanceOf(BusinessException.class);
        // It may see the company's requests
        assertThat(service.findMine()).extracting(FeedAccess::getId).containsExactly(a.getId());

        signInAs(C1);
        assertThat(service.requireUsable(a.getId(), token).getId()).isEqualTo(a.getId());
    }

    @Test
    void anotherCompanyCannotSeeCollectOrUseTheAccess() {
        FeedAccess a = approved("batch-1");
        String token = service.collectToken(a.getId());

        signInAs(C2);
        assertThat(service.findMine()).isEmpty();
        assertThatThrownBy(() -> service.collectToken(a.getId())).isInstanceOf(TenantIsolationException.class);
        assertThatThrownBy(() -> service.requireUsable(a.getId(), token))
                .isInstanceOf(TenantIsolationException.class);
        assertThatThrownBy(() -> service.close(a.getId())).isInstanceOf(TenantIsolationException.class);
    }

    @Test
    void anUnenrolledOrSuspendedCompanyCannotRequest() {
        signInAs(new Caller("c9", "c9", "Unknown", false, false));
        assertThatThrownBy(() -> pending("batch-1")).hasMessageContaining("not enrolled");

        as(OPERATOR, () -> companies.suspend("c2"));
        signInAs(C2);
        assertThatThrownBy(() -> pending("batch-1")).hasMessageContaining("suspended");

        assertThat(jdbc.queryForObject("select count(*) from warehouse.feed_access", Integer.class)).isZero();
    }

    @Test
    void anInvalidRequestIsRefused() {
        BigDecimal kg = BigDecimal.TEN;
        List<String> feeds = List.of("Grower");
        for (AccessRequest bad : List.of(
                new AccessRequest(" ", "Batch", List.of(), feeds, kg, today, today),
                new AccessRequest("b", " ", List.of(), feeds, kg, today, today),
                new AccessRequest("b", "Batch", List.of(" "), feeds, kg, today, today),
                new AccessRequest("b", "Batch", List.of(), List.of(), kg, today, today),
                new AccessRequest("b", "Batch", List.of(), List.of(" "), kg, today, today),
                new AccessRequest("b", "Batch", List.of(), feeds, BigDecimal.ZERO, today, today),
                new AccessRequest("b", "Batch", List.of(), feeds, new BigDecimal("1.0001"), today, today),
                new AccessRequest("b", "Batch", List.of(), feeds, null, today, today),
                new AccessRequest("b", "Batch", List.of(), feeds, kg, today.plusDays(1), today),
                new AccessRequest("b", "Batch", List.of(), feeds, kg, today.minusDays(2), today.minusDays(1)),
                new AccessRequest("b", "Batch", List.of(), feeds, kg, null, today))) {
            assertThatThrownBy(() -> service.request(bad)).as(bad.toString()).isInstanceOf(BusinessException.class);
        }
        assertThat(service.findMine()).isEmpty();
    }

    @Test
    void pendingOrExpiredAccessGivesNoToken() {
        FeedAccess pending = pending("batch-1");
        assertThatThrownBy(() -> service.collectToken(pending.getId())).hasMessageContaining("not approved");

        FeedAccess a = approved("batch-2");
        String token = service.collectToken(a.getId());
        jdbc.update("update warehouse.feed_access set valid_to = ? where id = ?", today.minusDays(4), a.getId());

        assertThatThrownBy(() -> service.collectToken(a.getId())).hasMessageContaining("expired");
        assertThatThrownBy(() -> service.requireUsable(a.getId(), token)).hasMessageContaining("expired");
    }

    @Test
    void aMissingTokenIsNotValid() {
        FeedAccess a = approved("batch-1");

        assertThatThrownBy(() -> service.requireUsable(a.getId(), null)).hasMessageContaining("not valid");
        assertThatThrownBy(() -> service.requireUsable(a.getId(), "")).hasMessageContaining("not valid");
        service.collectToken(a.getId());
        assertThatThrownBy(() -> service.requireUsable(a.getId(), "guess")).hasMessageContaining("not valid");
    }

    @Test
    void theAccountClosesItsAccessOnceAndTheTokenStopsWorking() {
        FeedAccess pending = pending("batch-1");
        FeedAccess approved = approved("batch-2");
        String token = service.collectToken(approved.getId());

        assertThat(service.close(pending.getId()).getStatus()).isEqualTo(AccessStatus.CLOSED);
        assertThat(service.close(approved.getId()).getStatus()).isEqualTo(AccessStatus.CLOSED);
        assertThat(service.close(approved.getId()).getStatus()).isEqualTo(AccessStatus.CLOSED);

        assertThatThrownBy(() -> service.requireUsable(approved.getId(), token)).hasMessageContaining("closed");
        assertThatThrownBy(() -> service.collectToken(approved.getId())).isInstanceOf(BusinessException.class);
    }

    @Test
    void closingAFinalAccessLeavesItAsItIs() {
        FeedAccess a = approved("batch-1");
        as(OPERATOR, () -> service.revoke(a.getId()));

        assertThat(service.close(a.getId()).getStatus()).isEqualTo(AccessStatus.REVOKED);
    }

    @Test
    void theOperatorListsEveryCompanysRequestsNewestFirst() {
        FeedAccess first = pending("batch-1");
        FeedAccess second = as(C2, () -> pending("batch-1"));
        FeedAccess third = approved("batch-2");

        assertThat(as(OPERATOR, () -> service.findAll(null))).extracting(FeedAccess::getId)
                .containsExactly(third.getId(), second.getId(), first.getId());
        assertThat(as(OPERATOR, () -> service.findAll(AccessStatus.PENDING))).extracting(FeedAccess::getId)
                .containsExactly(second.getId(), first.getId());
    }

    @Test
    void aCompanyCannotApproveRejectOrRevoke() {
        FeedAccess a = pending("batch-1");

        // The tenant guard admits the company's own record, so the service checks the role as well as SecurityConfig
        assertThatThrownBy(() -> service.approve(a.getId(), approval())).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> service.reject(a.getId())).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> service.revoke(a.getId())).isInstanceOf(AccessDeniedException.class);
        assertThat(status(a)).isEqualTo("PENDING");
    }

    @Test
    void aCloseThatRacesAnApprovalWaitsForItAndClosesTheApprovedAccess() {
        FeedAccess a = pending("batch-1");

        FeedAccess closed = whileUncommitted(OPERATOR, () -> service.approve(a.getId(), approval()),
                C1, () -> service.close(a.getId()));

        assertThat(closed.getStatus()).isEqualTo(AccessStatus.CLOSED);
        assertThat(closed.getMaxKgPerDay()).isEqualByComparingTo("120");
        assertThat(status(a)).isEqualTo("CLOSED");
    }

    @Test
    void aRevokeThatRacesACloseWaitsAndIsRefused() {
        FeedAccess a = approved("batch-1");

        assertThatThrownBy(() -> whileUncommitted(C1, () -> service.close(a.getId()),
                OPERATOR, () -> service.revoke(a.getId())))
                .hasCauseInstanceOf(BusinessException.class);

        assertThat(status(a)).isEqualTo("CLOSED");
    }

    /** Runs {@code second} while {@code first}'s transaction holds its locks, and commits first once second waits. */
    private <T> T whileUncommitted(Caller firstCaller, Supplier<?> first, Caller secondCaller, Supplier<T> second) {
        CountDownLatch done = new CountDownLatch(1);
        CountDownLatch commit = new CountDownLatch(1);
        try (ExecutorService threads = Executors.newFixedThreadPool(2)) {
            CompletableFuture<?> one = CompletableFuture.supplyAsync(() -> as(firstCaller, () ->
                    new TransactionTemplate(transactionManager).execute(status -> {
                        Object result = first.get();
                        done.countDown();
                        await(commit);
                        return result;
                    })), threads);
            await(done);
            CompletableFuture<T> two = CompletableFuture.supplyAsync(() -> as(secondCaller, second), threads);
            try {
                awaitALockWait(two);
            } finally {
                commit.countDown();
            }
            one.join();
            return two.join();
        }
    }

    private static void await(CountDownLatch latch) {
        try {
            assertThat(latch.await(20, TimeUnit.SECONDS)).isTrue();
        } catch (InterruptedException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Returns once a database session waits for a lock, or the work ends without having to. */
    private void awaitALockWait(CompletableFuture<?> work) {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20);
        while (!work.isDone() && jdbc.queryForObject(
                "select count(*) from pg_stat_activity where wait_event_type = 'Lock'", Integer.class) == 0) {
            assertThat(System.nanoTime()).isLessThan(deadline);
            Thread.onSpinWait();
        }
    }
}
