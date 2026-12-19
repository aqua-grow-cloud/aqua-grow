package com.aquagrow.warehouse.idempotency;

import com.aquagrow.warehouse.exception.BusinessException;
import com.aquagrow.warehouse.security.Caller;
import com.aquagrow.warehouse.security.CallerContext;
import com.aquagrow.warehouse.security.TenantIsolationException;
import com.aquagrow.warehouse.support.PostgresTest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@PostgresTest
@Import(IdempotencyService.class)
class IdempotencyServiceTest {

    @Autowired IdempotencyService idempotency;
    @Autowired PlatformTransactionManager transactionManager;
    @Autowired JdbcTemplate jdbc;

    private final AtomicInteger runs = new AtomicInteger();

    /** A response: a fresh id each time the action runs, so only a replay can be equal to an earlier one. */
    record Result(String id, BigDecimal kg) {
    }

    record Body(String operation, String feedType, BigDecimal kg) {
    }

    private static final Body BODY = new Body("draw", "Grower", new BigDecimal("12.5"));

    @BeforeEach
    @AfterEach
    void clear() {
        CallerContext.clear();
        jdbc.update("delete from warehouse.idempotency_keys");
    }

    private Result act() {
        runs.incrementAndGet();
        return new Result(UUID.randomUUID().toString(), new BigDecimal("12.500"));
    }

    private Result execute(String company, String key, Object body) {
        return idempotency.execute(company, key, body, Result.class, this::act);
    }

    private int rows() {
        return jdbc.queryForObject("select count(*) from warehouse.idempotency_keys", Integer.class);
    }

    @Test
    void theSameKeyAndBodyRunsTheActionOnceAndReturnsTheFirstResult() {
        Result first = execute("c1", "k1", BODY);
        Result again = execute("c1", "k1", new Body("draw", "Grower", new BigDecimal("12.5")));

        assertThat(again).isEqualTo(first);
        assertThat(runs).hasValue(1);
        assertThat(jdbc.queryForObject("select tenant_id from warehouse.idempotency_keys where idem_key = 'k1'",
                String.class)).isEqualTo("c1");
    }

    @Test
    void theSameKeyWithAnotherBodyIsRefused() {
        execute("c1", "k1", BODY);

        assertThatThrownBy(() -> execute("c1", "k1", new Body("draw", "Grower", new BigDecimal("13"))))
                .isInstanceOfSatisfying(IdempotencyConflictException.class,
                        e -> assertThat(e.getReason()).isEqualTo(IdempotencyConflictException.Reason.OTHER_REQUEST));
        assertThatThrownBy(() -> execute("c1", "k1", new Body("return", "Grower", new BigDecimal("12.5"))))
                .isInstanceOf(IdempotencyConflictException.class);
        assertThat(runs).hasValue(1);
    }

    @Test
    void aThrownActionLeavesNoKeyAndTheSameKeyRunsAgain() {
        assertThatThrownBy(() -> idempotency.execute("c1", "k1", BODY, Result.class, () -> {
            runs.incrementAndGet();
            throw new BusinessException("Not enough Grower in stock");
        })).isInstanceOf(BusinessException.class);
        assertThat(rows()).isZero();

        execute("c1", "k1", BODY);

        assertThat(runs).hasValue(2);
        assertThat(rows()).isOne();
    }

    @Test
    void theActionsOwnWritesRollBackWithTheKeyAndCommitWithIt() {
        assertThatThrownBy(() -> idempotency.execute("c1", "k1", BODY, Result.class, () -> {
            jdbc.update("insert into warehouse.idempotency_keys (id, tenant_id, idem_key, burned, created_at) "
                    + "values ('x', 'c9', 'written by the action', false, now())");
            throw new BusinessException("refused");
        })).isInstanceOf(BusinessException.class);
        assertThat(rows()).isZero();

        idempotency.execute("c1", "k1", BODY, Result.class, () -> {
            jdbc.update("insert into warehouse.idempotency_keys (id, tenant_id, idem_key, burned, created_at) "
                    + "values ('x', 'c9', 'written by the action', false, now())");
            return act();
        });
        assertThat(rows()).isEqualTo(2);
    }

    @Test
    void aBlankOrOverlongKeyIsRefused() {
        for (String key : new String[] {null, "", "   ", "k".repeat(256)}) {
            assertThatThrownBy(() -> execute("c1", key, BODY)).as("key %s", key)
                    .isInstanceOf(BusinessException.class);
            assertThatThrownBy(() -> idempotency.burn("c1", key, Result.class)).as("key %s", key)
                    .isInstanceOf(BusinessException.class);
        }
        assertThat(runs).hasValue(0);
        assertThat(rows()).isZero();
    }

    @Test
    void twoCompaniesMayUseTheSameKey() {
        Result one = execute("c1", "k1", BODY);
        Result two = execute("c2", "k1", BODY);

        assertThat(two).isNotEqualTo(one);
        assertThat(runs).hasValue(2);
        assertThat(jdbc.queryForList("select tenant_id from warehouse.idempotency_keys order by tenant_id",
                String.class)).containsExactly("c1", "c2");
    }

    @Test
    void aCompanyStoresResponsesOnlyUnderItsOwnName() {
        CallerContext.set(new Caller("c1-branch", "c1", "Blue Farm", false, false));

        Result first = execute("c1", "k1", BODY);
        assertThat(execute("c1", "k1", BODY)).isEqualTo(first);
        assertThatThrownBy(() -> execute("c2", "k2", BODY)).isInstanceOf(TenantIsolationException.class);
        assertThatThrownBy(() -> idempotency.burn("c2", "k1", Result.class))
                .isInstanceOf(TenantIsolationException.class);

        assertThat(runs).hasValue(1);
        assertThat(rows()).isOne();
    }

    @Test
    void twoConcurrentRequestsWithOneKeyRunTheActionOnce() {
        CountDownLatch inAction = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        try (ExecutorService threads = Executors.newFixedThreadPool(2)) {
            CompletableFuture<Result> first = CompletableFuture.supplyAsync(
                    () -> idempotency.execute("c1", "k1", BODY, Result.class, () -> {
                        inAction.countDown();
                        await(release);
                        return act();
                    }), threads);
            await(inAction);
            CompletableFuture<Result> second = CompletableFuture.supplyAsync(() -> execute("c1", "k1", BODY), threads);
            try {
                awaitALockWait(second);
            } finally {
                release.countDown();
            }

            assertThat(second.join()).isEqualTo(first.join());
        }
        assertThat(runs).hasValue(1);
        assertThat(rows()).isOne();
    }

    @Test
    void whenTheFirstOfTwoConcurrentRequestsFailsTheSecondRuns() {
        CountDownLatch inAction = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        try (ExecutorService threads = Executors.newFixedThreadPool(2)) {
            CompletableFuture<Result> first = CompletableFuture.supplyAsync(
                    () -> idempotency.execute("c1", "k1", BODY, Result.class, () -> {
                        inAction.countDown();
                        await(release);
                        throw new BusinessException("refused");
                    }), threads);
            await(inAction);
            CompletableFuture<Result> second = CompletableFuture.supplyAsync(() -> execute("c1", "k1", BODY), threads);
            try {
                awaitALockWait(second);
            } finally {
                release.countDown();
            }

            assertThatThrownBy(first::join).hasCauseInstanceOf(BusinessException.class);
            assertThat(second.join()).isNotNull();
        }
        assertThat(runs).hasValue(1);
        assertThat(rows()).isOne();
    }

    @Test
    void burningAnUnusedKeyLeavesATombstoneThatRefusesTheRequest() {
        assertThat(idempotency.burn("c1", "k1", Result.class)).isEmpty();

        assertThatThrownBy(() -> execute("c1", "k1", BODY))
                .isInstanceOfSatisfying(IdempotencyConflictException.class,
                        e -> assertThat(e.getReason()).isEqualTo(IdempotencyConflictException.Reason.CANCELLED));
        assertThat(idempotency.burn("c1", "k1", Result.class)).isEmpty();
        assertThat(runs).hasValue(0);
        assertThat(rows()).isOne();
    }

    @Test
    void burningAUsedKeyReturnsItsResponseAndRefusesAReplay() {
        Result first = execute("c1", "k1", BODY);

        assertThat(idempotency.burn("c1", "k1", Result.class)).contains(first);
        assertThat(idempotency.burn("c1", "k1", Result.class)).contains(first);
        assertThatThrownBy(() -> execute("c1", "k1", BODY)).isInstanceOf(IdempotencyConflictException.class);
        assertThat(runs).hasValue(1);
    }

    @Test
    void aBurnThatRacesARunningRequestWaitsAndReturnsItsResponse() {
        CountDownLatch inAction = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        try (ExecutorService threads = Executors.newFixedThreadPool(2)) {
            CompletableFuture<Result> request = CompletableFuture.supplyAsync(
                    () -> idempotency.execute("c1", "k1", BODY, Result.class, () -> {
                        inAction.countDown();
                        await(release);
                        return act();
                    }), threads);
            await(inAction);
            CompletableFuture<Optional<Result>> burn = CompletableFuture.supplyAsync(
                    () -> idempotency.burn("c1", "k1", Result.class), threads);
            try {
                awaitALockWait(burn);
            } finally {
                release.countDown();
            }

            assertThat(burn.join()).contains(request.join());
        }
        assertThatThrownBy(() -> execute("c1", "k1", BODY)).isInstanceOf(IdempotencyConflictException.class);
        assertThat(runs).hasValue(1);
    }

    @Test
    void aBurnThatRacesAFailingRequestLeavesATombstone() {
        CountDownLatch inAction = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        try (ExecutorService threads = Executors.newFixedThreadPool(2)) {
            CompletableFuture<Result> request = CompletableFuture.supplyAsync(
                    () -> idempotency.execute("c1", "k1", BODY, Result.class, () -> {
                        inAction.countDown();
                        await(release);
                        throw new BusinessException("refused");
                    }), threads);
            await(inAction);
            CompletableFuture<Optional<Result>> burn = CompletableFuture.supplyAsync(
                    () -> idempotency.burn("c1", "k1", Result.class), threads);
            try {
                awaitALockWait(burn);
            } finally {
                release.countDown();
            }

            assertThatThrownBy(request::join).hasCauseInstanceOf(BusinessException.class);
            assertThat(burn.join()).isEmpty();
        }
        assertThatThrownBy(() -> execute("c1", "k1", BODY)).isInstanceOf(IdempotencyConflictException.class);
        assertThat(runs).hasValue(0);
    }

    @Test
    void aRequestThatRacesABurnWaitsAndIsRefused() {
        CountDownLatch burned = new CountDownLatch(1);
        CountDownLatch commit = new CountDownLatch(1);
        try (ExecutorService threads = Executors.newFixedThreadPool(2)) {
            CompletableFuture<Optional<Result>> burn = CompletableFuture.supplyAsync(
                    () -> new TransactionTemplate(transactionManager).execute(status -> {
                        Optional<Result> stored = idempotency.burn("c1", "k1", Result.class);
                        burned.countDown();
                        await(commit);
                        return stored;
                    }), threads);
            await(burned);
            CompletableFuture<Result> request = CompletableFuture.supplyAsync(() -> execute("c1", "k1", BODY), threads);
            try {
                awaitALockWait(request);
            } finally {
                commit.countDown();
            }

            assertThat(burn.join()).isEmpty();
            assertThatThrownBy(request::join).hasCauseInstanceOf(IdempotencyConflictException.class);
        }
        assertThat(runs).hasValue(0);
    }

    @Test
    void keysOlderThanNinetyDaysArePurged() {
        execute("c1", "old", BODY);
        execute("c1", "recent", BODY);
        idempotency.burn("c1", "old tombstone", Result.class);
        jdbc.update("update warehouse.idempotency_keys set created_at = now() - interval '91 days' "
                + "where idem_key in ('old', 'old tombstone')");
        jdbc.update("update warehouse.idempotency_keys set created_at = now() - interval '89 days' "
                + "where idem_key = 'recent'");

        assertThat(idempotency.purgeExpired()).isEqualTo(2);

        assertThat(jdbc.queryForList("select idem_key from warehouse.idempotency_keys", String.class))
                .containsExactly("recent");
    }

    @Test
    void theStoredResponseIsReadAsTheRequestedType() {
        List<String> first = idempotency.execute("c1", "k1", BODY, List.class, () -> List.of("a", "b"));

        assertThat(idempotency.execute("c1", "k1", BODY, List.class, () -> List.of("c"))).isEqualTo(first);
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
