package com.aquagrow.finance.idempotency;

import com.aquagrow.finance.exception.BusinessException;
import com.aquagrow.finance.security.Caller;
import com.aquagrow.finance.security.CallerContext;
import com.aquagrow.finance.support.PostgresTest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@PostgresTest
@Import(IdempotencyService.class)
class IdempotencyServiceTest {

    @Autowired IdempotencyService idempotency;
    @Autowired JdbcTemplate jdbc;

    private final AtomicInteger runs = new AtomicInteger();

    /** A response: a fresh id each time the action runs, so only a replay can be equal to an earlier one. */
    record Result(String id, BigDecimal amount) {
    }

    record Body(String type, BigDecimal amount) {
    }

    private static IdempotentRequest request(String operation, String amount, String... ids) {
        return IdempotentRequest.of(operation, new Body("Feed", new BigDecimal(amount)), ids);
    }

    private static final IdempotentRequest BODY = request("pay", "12.5");

    @BeforeEach
    @AfterEach
    void clear() {
        CallerContext.clear();
        jdbc.update("delete from finance.idempotency_keys");
    }

    private Result act() {
        runs.incrementAndGet();
        return new Result(UUID.randomUUID().toString(), new BigDecimal("12.500"));
    }

    private Result execute(String tenant, String key, Object body) {
        return execute(tenant, key, body, Result.class, this::act);
    }

    /** Signs the current thread in as the tenant, as the request filter does. */
    private <T> T execute(String tenant, String key, Object body, Class<T> type, Supplier<T> action) {
        CallerContext.set(new Caller(tenant, null, "ravi"));
        try {
            return idempotency.execute(key, body, type, action);
        } finally {
            CallerContext.clear();
        }
    }

    private int rows() {
        return jdbc.queryForObject("select count(*) from finance.idempotency_keys", Integer.class);
    }

    @Test
    void theSameKeyAndBodyRunsTheActionOnceAndReturnsTheFirstResult() {
        Result first = execute("t1", "k1", BODY);
        Result again = execute("t1", "k1", request("pay", "12.5"));

        assertThat(again).isEqualTo(first);
        assertThat(runs).hasValue(1);
        assertThat(jdbc.queryForObject("select tenant_id from finance.idempotency_keys where idem_key = 'k1'",
                String.class)).isEqualTo("t1");
    }

    @Test
    void theSameKeyWithAnotherBodyIsRefused() {
        execute("t1", "k1", BODY);

        assertThatThrownBy(() -> execute("t1", "k1", request("pay", "13")))
                .isInstanceOf(IdempotencyConflictException.class);
        assertThatThrownBy(() -> execute("t1", "k1", request("return", "12.5")))
                .isInstanceOf(IdempotencyConflictException.class);
        assertThatThrownBy(() -> execute("t1", "k1", request("pay", "12.5", "batch-2")))
                .isInstanceOf(IdempotencyConflictException.class);
        assertThat(runs).hasValue(1);
    }

    @Test
    void aThrownActionLeavesNoKeyAndTheSameKeyRunsAgain() {
        assertThatThrownBy(() -> execute("t1", "k1", BODY, Result.class, () -> {
            runs.incrementAndGet();
            throw new BusinessException("refused");
        })).isInstanceOf(BusinessException.class);
        assertThat(rows()).isZero();

        execute("t1", "k1", BODY);

        assertThat(runs).hasValue(2);
        assertThat(rows()).isOne();
    }

    @Test
    void theActionsOwnWritesRollBackWithTheKeyAndCommitWithIt() {
        assertThatThrownBy(() -> execute("t1", "k1", BODY, Result.class, () -> {
            jdbc.update("insert into finance.idempotency_keys (id, tenant_id, idem_key, operation, request_hash, created_at) "
                    + "values ('x', 't9', 'written by the action', 'other', 'h', now())");
            throw new BusinessException("refused");
        })).isInstanceOf(BusinessException.class);
        assertThat(rows()).isZero();

        execute("t1", "k1", BODY, Result.class, () -> {
            jdbc.update("insert into finance.idempotency_keys (id, tenant_id, idem_key, operation, request_hash, created_at) "
                    + "values ('x', 't9', 'written by the action', 'other', 'h', now())");
            return act();
        });
        assertThat(rows()).isEqualTo(2);
    }

    @Test
    void aBlankOrOverlongKeyIsRefused() {
        for (String key : new String[] {null, "", "   ", "k".repeat(256)}) {
            assertThatThrownBy(() -> execute("t1", key, BODY)).as("key %s", key)
                    .isInstanceOf(BusinessException.class);
        }
        assertThat(runs).hasValue(0);
        assertThat(rows()).isZero();
    }

    @Test
    void twoTenantsMayUseTheSameKey() {
        Result one = execute("t1", "k1", BODY);
        Result two = execute("t2", "k1", BODY);

        assertThat(two).isNotEqualTo(one);
        assertThat(runs).hasValue(2);
        assertThat(jdbc.queryForList("select tenant_id from finance.idempotency_keys order by tenant_id",
                String.class)).containsExactly("t1", "t2");
    }

    @Test
    void twoConcurrentRequestsWithOneKeyRunTheActionOnce() {
        CountDownLatch inAction = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        try (ExecutorService threads = Executors.newFixedThreadPool(2)) {
            CompletableFuture<Result> first = CompletableFuture.supplyAsync(
                    () -> execute("t1", "k1", BODY, Result.class, () -> {
                        inAction.countDown();
                        await(release);
                        return act();
                    }), threads);
            await(inAction);
            CompletableFuture<Result> second = CompletableFuture.supplyAsync(() -> execute("t1", "k1", BODY), threads);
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
                    () -> execute("t1", "k1", BODY, Result.class, () -> {
                        inAction.countDown();
                        await(release);
                        throw new BusinessException("refused");
                    }), threads);
            await(inAction);
            CompletableFuture<Result> second = CompletableFuture.supplyAsync(() -> execute("t1", "k1", BODY), threads);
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

    /** A shared key without an owner would be readable by anyone. */
    @Test
    void withoutASignedInTenantNothingRuns() {
        assertThatThrownBy(() -> idempotency.execute("k1", BODY, Result.class, this::act))
                .isInstanceOf(IllegalStateException.class);
        assertThat(runs).hasValue(0);
    }

    @Test
    void aRequestMustNameItsOperation() {
        assertThatThrownBy(() -> execute("t1", "k1", new Body("Feed", BigDecimal.ONE)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> execute("t1", "k1", IdempotentRequest.of(" ", null)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(rows()).isZero();
    }

    @Test
    void keysOlderThanNinetyDaysArePurged() {
        execute("t1", "old", BODY);
        execute("t1", "recent", BODY);
        jdbc.update("update finance.idempotency_keys set created_at = now() - interval '91 days' "
                + "where idem_key = 'old'");
        jdbc.update("update finance.idempotency_keys set created_at = now() - interval '89 days' "
                + "where idem_key = 'recent'");

        assertThat(idempotency.purgeExpired()).isOne();

        assertThat(jdbc.queryForList("select idem_key from finance.idempotency_keys", String.class))
                .containsExactly("recent");
    }

    @Test
    void theStoredResponseIsReadAsTheRequestedType() {
        List<String> first = execute("t1", "k1", BODY, List.class, () -> List.of("a", "b"));

        assertThat(execute("t1", "k1", BODY, List.class, () -> List.of("c"))).isEqualTo(first);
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
