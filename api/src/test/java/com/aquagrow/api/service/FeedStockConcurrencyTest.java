package com.aquagrow.api.service;

import com.aquagrow.api.exception.BusinessException;
import com.aquagrow.api.model.*;
import com.aquagrow.api.repository.*;
import com.aquagrow.api.security.TenantContext;
import com.aquagrow.api.support.PostgresTest;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDate;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Requests that change the same feed stock at the same time. Each test holds one request's transaction
 * open until the other is waiting on one of its locks, so the two overlap the same way on every run.
 */
@PostgresTest
@Import({FeedService.class, FeedOrderService.class})
class FeedStockConcurrencyTest {

    private static final String TENANT = "tenant-1";
    private static final String FEED = "Grower";

    @Autowired private FeedService feedService;
    @Autowired private FeedOrderService feedOrderService;
    @Autowired private FeedOrderRepository feedOrderRepository;
    @Autowired private FeedStockRepository feedStockRepository;
    @Autowired private SupplierRepository supplierRepository;
    @Autowired private JdbcTemplate jdbcTemplate;
    @Autowired private PlatformTransactionManager transactionManager;
    @Autowired private EntityManager entityManager;

    private String stockId;

    @BeforeEach
    void setUp() {
        jdbcTemplate.execute("TRUNCATE feed_logs, feed_stock, feed_orders, suppliers CASCADE");
        TenantContext.setTenantId(TENANT);
        stockId = feedStockRepository.save(FeedStock.builder()
                .feedType(FEED).currentStock(100.0).threshold(10.0).tenantId(TENANT).build()).getId();
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    @Test
    void restore_keepsAConcurrentDeduction() {
        String id = feedService.createFeedLog(feeding(10)).getId();

        overlap(() -> feedService.createFeedLog(feeding(30)),
                () -> feedService.deleteFeedLog(id));

        assertThat(stock()).isEqualTo(70);
    }

    @Test
    void restore_keepsAConcurrentRestore() {
        String first = feedService.createFeedLog(feeding(10)).getId();
        String second = feedService.createFeedLog(feeding(20)).getId();

        overlap(() -> feedService.deleteFeedLog(first),
                () -> feedService.deleteFeedLog(second));

        assertThat(stock()).isEqualTo(100);
    }

    @Test
    void deleteFeedLog_twiceAtOnce_restoresOnce() {
        String id = feedService.createFeedLog(feeding(10)).getId();

        overlap(() -> feedService.deleteFeedLog(id),
                () -> assertThatThrownBy(() -> feedService.deleteFeedLog(id))
                        .isInstanceOf(BusinessException.class));

        assertThat(stock()).isEqualTo(100);
    }

    @Test
    void updateFeedLog_twiceAtOnce_countsOnlyTheLastAmount() {
        String id = feedService.createFeedLog(feeding(10)).getId();

        overlap(() -> feedService.updateFeedLog(id, feeding(25)),
                () -> feedService.updateFeedLog(id, feeding(40)));

        assertThat(stock()).isEqualTo(60);
    }

    @Test
    void receiveOrder_keepsAConcurrentDeduction() {
        String orderId = order();

        overlap(() -> feedService.createFeedLog(feeding(30)),
                () -> feedOrderService.receiveOrder(orderId));

        assertThat(stock()).isEqualTo(110);
    }

    @Test
    void receiveOrder_twiceAtOnce_addsStockOnce() {
        String orderId = order();

        overlap(() -> {
            // Holds back the other receipt's stock read until this one commits, so that a receipt which
            // only checked the status up front would add the quantity to the already updated balance.
            jdbcTemplate.execute("LOCK TABLE feed_stock IN ACCESS EXCLUSIVE MODE");
            feedOrderService.receiveOrder(orderId);
        }, () -> feedOrderService.receiveOrder(orderId));

        assertThat(stock()).isEqualTo(140);
        assertThat(feedOrderRepository.findById(orderId).orElseThrow().getStatus()).isEqualTo(OrderStatus.RECEIVED);
    }

    /**
     * Runs {@code first} in a transaction, starts {@code second} on another thread, and commits the first
     * only once the second is blocked by it.
     */
    private void overlap(Runnable first, Runnable second) {
        CompletableFuture<Void> other = new TransactionTemplate(transactionManager).execute(status -> {
            first.run();
            entityManager.flush();
            CompletableFuture<Void> started = CompletableFuture.runAsync(() -> {
                TenantContext.setTenantId(TENANT);
                try {
                    second.run();
                } finally {
                    TenantContext.clear();
                }
            });
            awaitBlocked(started);
            return started;
        });
        other.orTimeout(10, TimeUnit.SECONDS).join();
    }

    private void awaitBlocked(CompletableFuture<Void> request) {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (jdbcTemplate.queryForObject("SELECT count(*) FROM pg_locks WHERE NOT granted", Long.class) == 0) {
            if (request.isDone()) {
                request.join();
                throw new AssertionError("The second request finished without waiting for the first");
            }
            if (System.nanoTime() > deadline) {
                throw new AssertionError("The second request never reached the first one's lock");
            }
            Thread.onSpinWait();
        }
    }

    private FeedLog feeding(double amount) {
        return FeedLog.builder().batchId("batch-1").date(LocalDate.now()).feedType(FEED).amount(amount).build();
    }

    private String order() {
        String supplierId = supplierRepository.save(Supplier.builder().name("Feeds Co").tenantId(TENANT).build())
                .getId();
        return feedOrderRepository.save(FeedOrder.builder()
                .feedType(FEED).quantity(40.0).supplierId(supplierId).tenantId(TENANT).build()).getId();
    }

    private double stock() {
        return feedStockRepository.findById(stockId).orElseThrow().getCurrentStock();
    }
}
