package com.aquagrow.warehouse.service;

import com.aquagrow.warehouse.dto.OrderMessageResponse;
import com.aquagrow.warehouse.dto.PurchaseOrderRequest;
import com.aquagrow.warehouse.dto.SupplierRequest;
import com.aquagrow.warehouse.exception.BusinessException;
import com.aquagrow.warehouse.model.OrderStatus;
import com.aquagrow.warehouse.model.PaymentStatus;
import com.aquagrow.warehouse.model.PurchaseOrder;
import com.aquagrow.warehouse.model.Supplier;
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
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@PostgresTest
@Import({PurchaseOrderService.class, SupplierService.class, OrderMessageService.class, StockService.class})
class PurchaseOrderServiceTest {

    @Autowired PurchaseOrderService orders;
    @Autowired SupplierService suppliers;
    @Autowired PlatformTransactionManager transactionManager;
    @Autowired JdbcTemplate jdbc;

    private String supplierId;

    @BeforeEach
    void haveASupplier() {
        clear();
        CallerContext.set(operator());
        supplierId = scoped(() -> suppliers.create(supplier("Feed Mill", List.of("Grower 3mm")))).getId();
    }

    @AfterEach
    void signOut() {
        CallerContext.clear();
        clear();
    }

    private void clear() {
        jdbc.update("delete from warehouse.purchase_orders");
        jdbc.update("delete from warehouse.suppliers");
        jdbc.update("delete from warehouse.stock_movements");
        jdbc.update("delete from warehouse.stock_items");
    }

    private static Caller operator() {
        return new Caller("operator", "operator", "Warehouse", true, false);
    }

    private static <T> T scoped(java.util.function.Supplier<T> work) {
        return OperatorScope.call(work);
    }

    private static SupplierRequest supplier(String name, List<String> feedTypes) {
        return new SupplierRequest(name, "071 111", "+27 82 123-4567", null, null, null, feedTypes, null);
    }

    private static BigDecimal number(String value) {
        return value == null ? null : new BigDecimal(value);
    }

    private PurchaseOrder create(String feedType, String quantity, String price) {
        return scoped(() -> orders.create(
                new PurchaseOrderRequest(supplierId, feedType, number(quantity), number(price), "urgent")));
    }

    private PurchaseOrder receive(PurchaseOrder order) {
        return scoped(() -> orders.receive(order.getId()));
    }

    private PurchaseOrder cancel(PurchaseOrder order) {
        return scoped(() -> orders.cancel(order.getId()));
    }

    private BigDecimal onHand() {
        return jdbc.queryForObject("select on_hand_kg from warehouse.stock_items", BigDecimal.class);
    }

    private List<String> receipts() {
        return jdbc.queryForList("select reference from warehouse.stock_movements", String.class);
    }

    private String status(PurchaseOrder order) {
        return jdbc.queryForObject("select status from warehouse.purchase_orders where id = ?", String.class,
                order.getId());
    }

    @Test
    void aNewOrderIsAPendingUnpaidOperatorRecord() {
        PurchaseOrder order = create(" Grower 3mm ", "500", "12.50");

        assertThat(order.getTenantId()).isEqualTo("operator");
        assertThat(order.getStatus()).isEqualTo(OrderStatus.PENDING);
        assertThat(order.getPaymentStatus()).isEqualTo(PaymentStatus.UNPAID);
        assertThat(order.getFeedType()).isEqualTo("Grower 3mm");
        assertThat(order.getOrderDate()).isNotNull();
        assertThat(scoped(() -> orders.findAll())).extracting(PurchaseOrder::getId).containsExactly(order.getId());
    }

    @Test
    void ordersAreListedNewestFirst() {
        PurchaseOrder first = create("Grower", "1", "1");
        PurchaseOrder second = create("Grower", "2", "1");

        assertThat(scoped(() -> orders.findAll())).extracting(PurchaseOrder::getId)
                .containsExactly(second.getId(), first.getId());
    }

    @Test
    void anOrderWithoutAPositiveQuantityOrPriceIsRefused() {
        for (String[] bad : new String[][] {
                {null, "1"}, {"0", "1"}, {"-5", "1"}, {"1.0001", "1"},
                {"1", null}, {"1", "0"}, {"1", "-1"}, {"1", "1.005"}}) {
            assertThatThrownBy(() -> create("Grower", bad[0], bad[1]))
                    .as("quantity %s, price %s", bad[0], bad[1])
                    .isInstanceOf(BusinessException.class);
        }
        assertThatThrownBy(() -> create(" ", "1", "1")).isInstanceOf(BusinessException.class);
        assertThat(scoped(() -> orders.findAll())).isEmpty();
    }

    @Test
    void anOrderFromAnUnknownSupplierIsRefused() {
        supplierId = "nobody";

        assertThatThrownBy(() -> create("Grower", "1", "1")).isInstanceOf(BusinessException.class);
    }

    @Test
    void confirmingAPendingOrderDatesIt() {
        PurchaseOrder order = create("Grower", "1", "1");

        PurchaseOrder confirmed = scoped(() -> orders.confirm(order.getId()));

        assertThat(confirmed.getStatus()).isEqualTo(OrderStatus.CONFIRMED);
        assertThat(confirmed.getConfirmationDate()).isNotNull();
        assertThat(scoped(() -> orders.confirm(order.getId())).getConfirmationDate())
                .isEqualTo(confirmed.getConfirmationDate());
    }

    @Test
    void receivingANewFeedTypeCreatesTheStockAndRecordsTheOrder() {
        PurchaseOrder order = create("Starter 1mm", "250.5", "20");

        PurchaseOrder received = receive(order);

        assertThat(received.getStatus()).isEqualTo(OrderStatus.RECEIVED);
        assertThat(received.getReceivedDate()).isNotNull();
        assertThat(onHand()).isEqualByComparingTo("250.5");
        assertThat(receipts()).containsExactly(order.getId());
    }

    @Test
    void receivingTwiceAddsTheStockOnce() {
        PurchaseOrder order = create("Grower", "100", "10");
        scoped(() -> orders.confirm(order.getId()));

        receive(order);
        PurchaseOrder again = receive(order);

        assertThat(again.getStatus()).isEqualTo(OrderStatus.RECEIVED);
        assertThat(onHand()).isEqualByComparingTo("100");
        assertThat(receipts()).hasSize(1);
    }

    @Test
    void aCancelledOrderCannotBeReceivedOrConfirmed() {
        PurchaseOrder order = create("Grower", "100", "10");
        cancel(order);

        assertThatThrownBy(() -> receive(order)).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> scoped(() -> orders.confirm(order.getId()))).isInstanceOf(BusinessException.class);
        assertThat(cancel(order).getStatus()).isEqualTo(OrderStatus.CANCELLED);
        assertThat(status(order)).isEqualTo("CANCELLED");
        assertThat(receipts()).isEmpty();
    }

    @Test
    void aReceivedOrderCannotBeCancelledOrConfirmed() {
        PurchaseOrder order = create("Grower", "100", "10");
        receive(order);

        assertThatThrownBy(() -> cancel(order)).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> scoped(() -> orders.confirm(order.getId()))).isInstanceOf(BusinessException.class);
        assertThat(status(order)).isEqualTo("RECEIVED");
    }

    @Test
    void anUnknownOrderIsRefused() {
        assertThatThrownBy(() -> scoped(() -> orders.receive("nothing"))).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> scoped(() -> orders.cancel("nothing"))).isInstanceOf(BusinessException.class);
    }

    @Test
    void paymentStatusChangesWithoutTouchingTheOrderStatus() {
        PurchaseOrder order = create("Grower", "100", "10");
        receive(order);

        PurchaseOrder paid = scoped(() -> orders.updatePayment(order.getId(), PaymentStatus.PARTIAL));

        assertThat(paid.getPaymentStatus()).isEqualTo(PaymentStatus.PARTIAL);
        assertThat(paid.getStatus()).isEqualTo(OrderStatus.RECEIVED);
    }

    @Test
    void twoConcurrentReceivesOfOneOrderAddTheStockOnce() throws Exception {
        PurchaseOrder order = create("Grower", "100", "10");

        PurchaseOrder second = whileUncommitted(() -> receive(order), () -> receive(order));

        assertThat(second.getStatus()).isEqualTo(OrderStatus.RECEIVED);
        assertThat(onHand()).isEqualByComparingTo("100");
        assertThat(receipts()).hasSize(1);
    }

    @Test
    void aCancelThatRacesAReceiveIsRefused() {
        PurchaseOrder order = create("Grower", "100", "10");

        assertThatThrownBy(() -> whileUncommitted(() -> receive(order), () -> cancel(order)))
                .hasCauseInstanceOf(BusinessException.class);
        assertThat(status(order)).isEqualTo("RECEIVED");
    }

    /** Runs {@code second} while {@code first}'s transaction holds its locks, and commits first once second waits. */
    private <T> T whileUncommitted(java.util.function.Supplier<?> first, java.util.function.Supplier<T> second) {
        CountDownLatch done = new CountDownLatch(1);
        CountDownLatch commit = new CountDownLatch(1);
        try (ExecutorService threads = Executors.newFixedThreadPool(2)) {
            CompletableFuture<?> one = CompletableFuture.supplyAsync(asOperator(() ->
                    new TransactionTemplate(transactionManager).execute(status -> {
                        Object result = first.get();
                        done.countDown();
                        await(commit);
                        return result;
                    })), threads);
            await(done);
            CompletableFuture<T> two = CompletableFuture.supplyAsync(asOperator(second), threads);
            try {
                awaitALockWait(two);
            } finally {
                commit.countDown();
            }
            one.join();
            return two.join();
        }
    }

    private static <T> java.util.function.Supplier<T> asOperator(java.util.function.Supplier<T> work) {
        return () -> {
            CallerContext.set(operator());
            try {
                return work.get();
            } finally {
                CallerContext.clear();
            }
        };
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

    @Test
    void anotherCompanyCannotReachTheSupplier() {
        CallerContext.set(new Caller("c1", "c1", "Farm c1", false, false));

        assertThat(suppliers.findAll()).isEmpty();
        assertThatThrownBy(() -> suppliers.delete(supplierId)).isInstanceOf(TenantIsolationException.class);
    }

    @Test
    void aSupplierIsUpdatedAndDeleted() {
        Supplier updated = scoped(() -> suppliers.update(supplierId, supplier("New Mill", List.of("Starter"))));

        assertThat(updated.getName()).isEqualTo("New Mill");
        assertThat(scoped(() -> suppliers.findAll())).singleElement()
                .satisfies(found -> assertThat(found.getFeedTypes()).containsExactly("Starter"));

        scoped(() -> {
            suppliers.delete(supplierId);
            return null;
        });
        assertThat(scoped(() -> suppliers.findAll())).isEmpty();
    }

    @Test
    void aSupplierWithOrdersCannotBeDeleted() {
        create("Grower", "1", "1");

        assertThatThrownBy(() -> scoped(() -> {
            suppliers.delete(supplierId);
            return null;
        })).isInstanceOf(BusinessException.class);
    }

    @Test
    void theOrderMessageFollowsTheApisTemplate() {
        PurchaseOrder order = create("Grower 3mm", "500", "12");

        OrderMessageResponse response = scoped(() -> orders.message(order.getId(), null, "Dock 2"));

        assertThat(response.message()).isEqualTo("""
                Feed Mill
                Grower 3mm
                Manager
                500 kg
                Dock 2

                Cell - +27 82 123-4567
                """);
        assertThat(response.phoneNumber()).isEqualTo("+27 82 123-4567");
        assertThat(response.whatsappLink()).startsWith("https://wa.me/+27821234567?text=Feed+Mill%0A");
    }

    @Test
    void aSuppliersOwnTemplateIsUsedAndWithoutANumberThereIsNoLink() {
        supplierId = scoped(() -> suppliers.create(new SupplierRequest("Bare", null, null, null, null, null, null,
                "{{quantity}} of {{feedType}} to {{location}} for {{contactPerson}}"))).getId();
        PurchaseOrder order = create("Grower", "40", "1");

        OrderMessageResponse response = scoped(() -> orders.message(order.getId(), "Sam", null));

        assertThat(response.message()).isEqualTo("40 of Grower to Warehouse for Sam");
        assertThat(response.whatsappLink()).isNull();
        assertThat(response.phoneNumber()).isNull();
    }
}
