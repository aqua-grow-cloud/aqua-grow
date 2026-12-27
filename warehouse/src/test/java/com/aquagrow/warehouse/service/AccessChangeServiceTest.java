package com.aquagrow.warehouse.service;

import com.aquagrow.warehouse.dto.AccessApproval;
import com.aquagrow.warehouse.dto.AccessChangeApproval;
import com.aquagrow.warehouse.dto.AccessChangeRequest;
import com.aquagrow.warehouse.dto.AccessRequest;
import com.aquagrow.warehouse.dto.AccessResponse;
import com.aquagrow.warehouse.dto.DrawRequest;
import com.aquagrow.warehouse.dto.DrawResult;
import com.aquagrow.warehouse.exception.BusinessException;
import com.aquagrow.warehouse.idempotency.IdempotencyService;
import com.aquagrow.warehouse.model.AccessChangeStatus;
import com.aquagrow.warehouse.model.AccessStatus;
import com.aquagrow.warehouse.model.FeedAccess;
import com.aquagrow.warehouse.model.FeedAccessChange;
import com.aquagrow.warehouse.repository.FeedAccessChangeRepository;
import com.aquagrow.warehouse.repository.FeedAccessRepository;
import com.aquagrow.warehouse.repository.StockItemRepository;
import com.aquagrow.warehouse.security.Caller;
import com.aquagrow.warehouse.security.CallerContext;
import com.aquagrow.warehouse.security.OperatorScope;
import com.aquagrow.warehouse.security.TenantIsolationException;
import com.aquagrow.warehouse.support.PostgresTest;
import com.aquagrow.warehouse.support.TestClock;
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
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** An access for Grower and Starter, 200 kg a day, which ends in six days. */
@PostgresTest
@Import({AccessChangeService.class, AccessService.class, LateEntry.class, DrawService.class, ReservationService.class,
        CompanyService.class, StockService.class, IdempotencyService.class, TestClock.Config.class})
class AccessChangeServiceTest {

    private static final Caller OPERATOR = new Caller("operator", "operator", "Warehouse", true, false);
    private static final Caller SYSTEM = new Caller(null, null, null, false, true);
    private static final Caller C1 = new Caller("c1", "c1", "Blue Farm", false, false);
    private static final Caller C1_BRANCH = new Caller("c1-north", "c1", "Blue Farm", false, false);
    private static final Caller C2 = new Caller("c2", "c2", "Green Farm", false, false);

    private static final Instant NOW = Instant.parse("2026-12-20T08:00:00Z");
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 20);
    private static final LocalDate END = TODAY.plusDays(6);
    private static final List<String> CURRENT = List.of("Grower", "Starter");

    @Autowired AccessChangeService changes;
    @Autowired AccessService accessService;
    @Autowired DrawService draws;
    @Autowired StockService stock;
    @Autowired StockItemRepository items;
    @Autowired FeedAccessRepository accesses;
    @Autowired FeedAccessChangeRepository changeRepository;
    @Autowired TestClock clock;
    @Autowired PlatformTransactionManager transactionManager;
    @Autowired JdbcTemplate jdbc;

    private FeedAccess access;
    private String token;

    @BeforeEach
    void setUp() {
        clear();
        clock.set(NOW);
        jdbc.update("insert into warehouse.companies (tenant_id, name, status, version) values "
                + "('c1', 'Blue Farm', 'ACTIVE', 0), ('c2', 'Green Farm', 'ACTIVE', 0)");
        as(OPERATOR, () -> stock.receive("Grower", kg(10000), "po-1"));
        String itemId = as(OPERATOR, () -> items.findByFeedKey("grower").orElseThrow().getId());
        as(OPERATOR, () -> stock.updateSettings(itemId, new BigDecimal("2.50"), null));
        access = approvedAccess("batch-1");
        token = as(C1, () -> accessService.collectToken(access.getId()));
    }

    @AfterEach
    void tearDown() {
        CallerContext.clear();
        clear();
    }

    private void clear() {
        for (String table : List.of("feed_issues", "reservations", "idempotency_keys", "company_prices",
                "stock_movements", "stock_items", "feed_access_changes", "feed_access", "companies")) {
            jdbc.update("delete from warehouse." + table);
        }
    }

    // --- Asking ---

    @Test
    void aChangeCannotReduceTheAccess() {
        assertThatThrownBy(() -> ask(CURRENT, 199, END.plusDays(1))).isInstanceOf(BusinessException.class)
                .hasMessageContaining("200 kg");
        assertThatThrownBy(() -> ask(CURRENT, 280, END.minusDays(1))).isInstanceOf(BusinessException.class)
                .hasMessageContaining(END.toString());
        assertThatThrownBy(() -> ask(List.of("Grower"), 280, END)).isInstanceOf(BusinessException.class)
                .hasMessageContaining("Starter");
        assertThat(changeRepositoryCount()).isZero();
    }

    @Test
    void aChangeMustChangeSomething() {
        assertThatThrownBy(() -> ask(CURRENT, 200, END)).isInstanceOf(BusinessException.class)
                .hasMessage("Change at least one value");
    }

    @Test
    void aFeedTypeInOtherLettersIsNotNew() {
        assertThatThrownBy(() -> ask(List.of("grower", " STARTER "), 200, END))
                .hasMessage("Change at least one value");

        FeedAccessChange change = ask(List.of("Finisher", "grower", "STARTER"), 200, END);
        approve(change, List.of("finisher", "GROWER", "starter"), 200, END);

        assertThat(current().getFeedTypes()).containsExactly("Grower", "Starter", "Finisher");
    }

    @Test
    void askingAgainReplacesTheWaitingChange() {
        FeedAccessChange first = ask(CURRENT, 240, END);
        FeedAccessChange second = ask(CURRENT, 280, END);

        assertThat(status(first)).isEqualTo("REPLACED");
        assertThat(status(second)).isEqualTo("PENDING");
        assertThatThrownBy(() -> approve(first, CURRENT, 240, END)).isInstanceOf(BusinessException.class)
                .hasMessage("This change is no longer waiting: it was replaced");
        assertThatThrownBy(() -> decline(first)).hasMessageContaining("replaced");
    }

    @Test
    void askingForTheSameAgainReturnsTheWaitingChange() {
        FeedAccessChange first = ask(CURRENT, 280, END);

        assertThat(ask(List.of("starter", "GROWER"), 280, END).getId()).isEqualTo(first.getId());
        assertThat(changeRepositoryCount()).isOne();
    }

    @Test
    void onlyAnApprovedAccessCanBeChanged() {
        FeedAccess pending = as(C1, () -> accessService.request(request("batch-2")));

        assertThatThrownBy(() -> as(C1, () -> changes.ask(pending.getId(),
                new AccessChangeRequest(CURRENT, kg(280), END)))).hasMessageContaining("Only an approved access");
    }

    @Test
    void onlyTheAccountThatHoldsTheAccessMayAsk() {
        AccessChangeRequest request = new AccessChangeRequest(CURRENT, kg(280), END);
        assertThatThrownBy(() -> as(C1_BRANCH, () -> changes.ask(access.getId(), request)))
                .isInstanceOf(BusinessException.class).hasMessageContaining("another account");
        assertThatThrownBy(() -> as(C2, () -> changes.ask(access.getId(), request)))
                .isInstanceOf(TenantIsolationException.class);
        jdbc.update("update warehouse.companies set status = 'SUSPENDED' where tenant_id = 'c1'");
        assertThatThrownBy(() -> as(C1, () -> changes.ask(access.getId(), request)))
                .isInstanceOf(BusinessException.class).hasMessageContaining("suspended");
        assertThat(changeRepositoryCount()).isZero();
    }

    // --- Deciding ---

    @Test
    void anApprovedChangeWorksWithTheTokenAlreadyHeld() {
        assertThatThrownBy(() -> draw(280, TODAY)).hasMessageContaining("daily maximum");
        FeedAccessChange change = ask(CURRENT, 280, TODAY.plusDays(90));
        assertThatThrownBy(() -> draw(280, TODAY)).hasMessageContaining("daily maximum");

        approve(change, CURRENT, 280, TODAY.plusDays(90));

        assertThat(draw(280, TODAY).issues()).hasSize(1);
        assertThat(current().getValidTo()).isEqualTo(TODAY.plusDays(90));
    }

    @Test
    void aRaisedMaximumAppliesToEarlierDates() {
        approve(ask(CURRENT, 280, END), CURRENT, 280, END);

        assertThat(draw(280, TODAY.minusDays(1)).issues()).hasSize(1);
    }

    @Test
    void aWaitingOrDeclinedChangeLeavesTheAccessAsItWas() {
        FeedAccessChange change = ask(List.of("Grower", "Starter", "Finisher"), 280, TODAY.plusDays(90));
        assertUnchanged();
        assertThat(draw(200, TODAY).issues()).hasSize(1);

        assertThat(decline(change).getStatus()).isEqualTo(AccessChangeStatus.DECLINED);

        assertUnchanged();
        assertThat(draw(200, TODAY.minusDays(1)).issues()).hasSize(1);
    }

    @Test
    void theOperatorMayGrantLessButNotLessThanNow() {
        LocalDate asked = TODAY.plusDays(90);
        FeedAccessChange change = ask(List.of("Grower", "Starter", "Finisher"), 280, asked);

        assertRefused(change, CURRENT, 199, asked);
        assertRefused(change, CURRENT, 281, asked);
        assertRefused(change, CURRENT, 280, END.minusDays(1));
        assertRefused(change, CURRENT, 280, asked.plusDays(1));
        assertRefused(change, List.of("Grower", "Starter", "Fry"), 280, asked);
        assertRefused(change, List.of("Grower", "Finisher"), 280, asked);
        assertRefused(change, CURRENT, 200, END);
        assertUnchanged();

        approve(change, CURRENT, 240, TODAY.plusDays(30));

        FeedAccess changed = current();
        assertThat(changed.getMaxKgPerDay()).isEqualByComparingTo("240");
        assertThat(changed.getValidTo()).isEqualTo(TODAY.plusDays(30));
        assertThat(changed.getFeedTypes()).containsExactly("Grower", "Starter");
    }

    @Test
    void aChangeRecordsWhatTheAccessWasBefore() {
        FeedAccessChange change = ask(CURRENT, 280, TODAY.plusDays(90));
        assertThat(change.getPreviousValidTo()).isNull();

        FeedAccessChange approved = approve(change, CURRENT, 240, TODAY.plusDays(30));

        assertThat(approved.getStatus()).isEqualTo(AccessChangeStatus.APPROVED);
        assertThat(approved.getDecidedAt()).isNotNull();
        assertThat(approved.getPreviousFeedTypes()).containsExactly("Grower", "Starter");
        assertThat(approved.getPreviousMaxKgPerDay()).isEqualByComparingTo("200");
        assertThat(approved.getPreviousValidTo()).isEqualTo(END);
        assertThat(approved.getGrantedFeedTypes()).containsExactly("Grower", "Starter");
        assertThat(approved.getGrantedMaxKgPerDay()).isEqualByComparingTo("240");
        assertThat(approved.getGrantedValidTo()).isEqualTo(TODAY.plusDays(30));
    }

    @Test
    void aCompanyCannotDecide() {
        FeedAccessChange change = ask(CURRENT, 280, END);

        assertThatThrownBy(() -> as(C1, () -> changes.approve(change.getId(),
                new AccessChangeApproval(CURRENT, kg(280), END)))).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> as(C1, () -> changes.decline(change.getId())))
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> as(C1, () -> changes.findAll(null))).isInstanceOf(AccessDeniedException.class);
        assertThat(status(change)).isEqualTo("PENDING");
    }

    // --- After the end ---

    @Test
    void aChangeSentInTimeCanBeApprovedAfterLateEntry() {
        LocalDate asked = TODAY.plusDays(30);
        moveTo(END.plusDays(3));
        FeedAccessChange change = ask(CURRENT, 200, asked);
        moveTo(END.plusDays(8));
        LocalDate missed = END.plusDays(5);
        assertThatThrownBy(() -> draw(100, missed)).hasMessageContaining("expired");

        approve(change, CURRENT, 200, asked);

        assertThat(draw(100, missed).issues()).hasSize(1);
    }

    @Test
    void anEndedAccessCannotBeChangedAfterLateEntry() {
        moveTo(END.plusDays(4));

        assertThatThrownBy(() -> ask(CURRENT, 200, TODAY.plusDays(30))).isInstanceOf(BusinessException.class)
                .hasMessageContaining("Request feed access again");
    }

    @Test
    void theNewEndCannotHavePassed() {
        moveTo(END.plusDays(3));

        assertThatThrownBy(() -> ask(CURRENT, 280, END.plusDays(2))).isInstanceOf(BusinessException.class)
                .hasMessageContaining("already passed");
    }

    @Test
    void aGrantThatHasAlreadyPassedIsRefused() {
        FeedAccessChange change = ask(CURRENT, 200, TODAY.plusDays(8));
        moveTo(TODAY.plusDays(12));

        assertThatThrownBy(() -> approve(change, CURRENT, 200, TODAY.plusDays(8)))
                .isInstanceOf(BusinessException.class).hasMessageContaining("already passed");
        assertThat(decline(change).getStatus()).isEqualTo(AccessChangeStatus.DECLINED);
    }

    @Test
    void aNewRequestIsRefusedWhileAChangeWaits() {
        FeedAccessChange change = ask(CURRENT, 200, TODAY.plusDays(30));
        moveTo(END.plusDays(8));
        AccessRequest again = new AccessRequest("batch-1", "Batch 1", List.of(), CURRENT, kg(200),
                END.plusDays(8), TODAY.plusDays(60));

        assertThatThrownBy(() -> as(C1, () -> accessService.request(again)))
                .hasMessage("Extend the current access instead");

        decline(change);
        assertThat(as(C1, () -> accessService.request(again)).getStatus()).isEqualTo(AccessStatus.PENDING);
    }

    @Test
    void revokingOrClosingCancelsTheWaitingChange() {
        FeedAccess second = approvedAccess("batch-2");
        FeedAccess third = approvedAccess("batch-3");
        AccessChangeRequest request = new AccessChangeRequest(CURRENT, kg(280), END);
        List<FeedAccessChange> waiting = List.of(access, second, third).stream()
                .map(one -> as(C1, () -> changes.ask(one.getId(), request))).toList();
        assertThat(as(OPERATOR, () -> changes.findAll(AccessChangeStatus.PENDING))).hasSize(3);

        as(OPERATOR, () -> accessService.revoke(access.getId()));
        as(C1, () -> accessService.close(second.getId()));
        as(SYSTEM, () -> accessService.closeAsSystem("c1", third.getId()));

        assertThat(waiting).extracting(this::status).containsOnly("CANCELLED");
        assertThat(as(OPERATOR, () -> changes.findAll(AccessChangeStatus.PENDING))).isEmpty();
        assertThat(as(OPERATOR, () -> changes.findAll(null))).hasSize(3);
        assertThatThrownBy(() -> decline(waiting.getFirst())).hasMessageContaining("cancelled");
    }

    // --- With a newer request, which the farm api feeds from ---

    @Test
    void anEndedAccessWithANewerRequestIsNoLongerCurrent() {
        newerRequestWhileLateEntryIsOpen();

        AccessResponse old = as(C1, () -> accessService.toResponse(accesses.findById(access.getId()).orElseThrow()));

        assertThat(old.drawable()).isFalse();
        assertThat(old.changeable()).isFalse();
        assertThatThrownBy(() -> ask(CURRENT, 280, TODAY.plusDays(30))).isInstanceOf(BusinessException.class)
                .hasMessageContaining("newer request");
    }

    @Test
    void theBatchCanAskAgainOnceItsNewerRequestIsRejected() {
        FeedAccess newer = newerRequestWhileLateEntryIsOpen();
        assertThatThrownBy(() -> as(C1, () -> accessService.request(later())))
                .hasMessageContaining("already has an open request");

        as(OPERATOR, () -> accessService.reject(newer.getId()));

        assertThat(as(C1, () -> accessService.request(later())).getStatus()).isEqualTo(AccessStatus.PENDING);
    }

    /** As before late entry existed: a new request was taken as soon as the access had ended. */
    private FeedAccess newerRequestWhileLateEntryIsOpen() {
        moveTo(END.plusDays(4));
        FeedAccess newer = as(C1, () -> accessService.request(later()));
        moveTo(END.plusDays(1));
        return newer;
    }

    private AccessRequest later() {
        return new AccessRequest("batch-1", "Batch 1", List.of(), CURRENT, kg(200), END.plusDays(1),
                TODAY.plusDays(60));
    }

    // --- At the same moment ---

    @Test
    void aDrawThatWaitsForAnApprovalSeesTheNewMaximum() {
        FeedAccessChange change = ask(CURRENT, 280, END);

        DrawResult drawn = whileUncommitted(OPERATOR, () -> changes.approve(change.getId(),
                new AccessChangeApproval(CURRENT, kg(280), END)), C1, () -> draws.draw(drawRequest(280, TODAY), token));

        assertThat(drawn.issues()).hasSize(1);
    }

    @Test
    void twoChangesAskedAtOnceLeaveOneWaiting() {
        whileUncommitted(C1, () -> changes.ask(access.getId(), new AccessChangeRequest(CURRENT, kg(240), END)),
                C1, () -> changes.ask(access.getId(), new AccessChangeRequest(CURRENT, kg(280), END)));

        assertThat(jdbc.queryForList("select asked_max_kg_per_day::int || ' ' || status from "
                + "warehouse.feed_access_changes order by asked_max_kg_per_day", String.class))
                .containsExactly("240 REPLACED", "280 PENDING");
    }

    @Test
    void anApprovalThatWaitsForAnotherActionIsRefused() {
        FeedAccessChange first = ask(CURRENT, 240, END);
        assertApprovalRefusedAfter(first, C1, () -> changes.ask(access.getId(),
                new AccessChangeRequest(CURRENT, kg(280), END)), "replaced");
        assertUnchanged();

        FeedAccessChange second = pendingChange();
        assertApprovalRefusedAfter(second, OPERATOR, () -> accessService.revoke(access.getId()), "cancelled");

        FeedAccess other = approvedAccess("batch-2");
        FeedAccessChange third = as(C1, () -> changes.ask(other.getId(),
                new AccessChangeRequest(CURRENT, kg(240), END)));
        assertApprovalRefusedAfter(third, C1, () -> accessService.close(other.getId()), "cancelled");
    }

    private void assertApprovalRefusedAfter(FeedAccessChange change, Caller caller, Supplier<?> action, String why) {
        assertThatThrownBy(() -> whileUncommitted(caller, action, OPERATOR, () -> changes.approve(change.getId(),
                new AccessChangeApproval(CURRENT, kg(240), END)))).hasCauseInstanceOf(BusinessException.class)
                .hasMessageContaining(why);
    }

    // --- Helpers ---

    private static BigDecimal kg(double kg) {
        return BigDecimal.valueOf(kg);
    }

    private void moveTo(LocalDate date) {
        clock.set(NOW.plus(ChronoUnit.DAYS.between(TODAY, date), ChronoUnit.DAYS));
    }

    private AccessRequest request(String batchId) {
        return new AccessRequest(batchId, "Batch " + batchId, List.of("Pond A"), CURRENT, kg(200),
                TODAY.minusDays(10), END);
    }

    private FeedAccess approvedAccess(String batchId) {
        FeedAccess pending = as(C1, () -> accessService.request(request(batchId)));
        return as(OPERATOR, () -> accessService.approve(pending.getId(),
                new AccessApproval(CURRENT, kg(200), TODAY.minusDays(10), END)));
    }

    private FeedAccessChange ask(List<String> feedTypes, double maxKg, LocalDate validTo) {
        return as(C1, () -> changes.ask(access.getId(), new AccessChangeRequest(feedTypes, kg(maxKg), validTo)));
    }

    private FeedAccessChange approve(FeedAccessChange change, List<String> feedTypes, double maxKg,
                                     LocalDate validTo) {
        return as(OPERATOR, () -> changes.approve(change.getId(),
                new AccessChangeApproval(feedTypes, kg(maxKg), validTo)));
    }

    private FeedAccessChange decline(FeedAccessChange change) {
        return as(OPERATOR, () -> changes.decline(change.getId()));
    }

    private void assertRefused(FeedAccessChange change, List<String> feedTypes, double maxKg, LocalDate validTo) {
        assertThatThrownBy(() -> approve(change, feedTypes, maxKg, validTo)).isInstanceOf(BusinessException.class);
        assertThat(status(change)).isEqualTo("PENDING");
    }

    private void assertUnchanged() {
        FeedAccess now = current();
        assertThat(now.getStatus()).isEqualTo(AccessStatus.APPROVED);
        assertThat(now.getFeedTypes()).containsExactly("Grower", "Starter");
        assertThat(now.getMaxKgPerDay()).isEqualByComparingTo("200");
        assertThat(now.getValidTo()).isEqualTo(END);
    }

    private DrawRequest drawRequest(double kg, LocalDate date) {
        return new DrawRequest(access.getId(), "Grower", List.of(new DrawRequest.Line(date, kg(kg))), List.of());
    }

    private DrawResult draw(double kg, LocalDate date) {
        return as(C1, () -> draws.draw(drawRequest(kg, date), token));
    }

    private FeedAccess current() {
        return as(OPERATOR, () -> accesses.findById(access.getId()).orElseThrow());
    }

    private FeedAccessChange pendingChange() {
        return as(OPERATOR, () -> changeRepository.findByAccessIdAndStatus(access.getId(),
                AccessChangeStatus.PENDING).orElseThrow());
    }

    private String status(FeedAccessChange change) {
        return jdbc.queryForObject("select status from warehouse.feed_access_changes where id = ?", String.class,
                change.getId());
    }

    private int changeRepositoryCount() {
        return jdbc.queryForObject("select count(*) from warehouse.feed_access_changes", Integer.class);
    }

    private static <T> T as(Caller caller, Supplier<T> work) {
        Caller before = CallerContext.get();
        CallerContext.set(caller);
        try {
            return caller.operator() || caller.system() ? OperatorScope.call(work) : work.get();
        } finally {
            CallerContext.set(before);
        }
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
