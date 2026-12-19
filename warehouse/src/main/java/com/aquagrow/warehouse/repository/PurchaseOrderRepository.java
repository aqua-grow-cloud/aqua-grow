package com.aquagrow.warehouse.repository;

import com.aquagrow.warehouse.model.PaymentStatus;
import com.aquagrow.warehouse.model.PurchaseOrder;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;

/**
 * The status updates say in their {@code where} clause which orders may change, and return how many did: a second
 * request waits for the first and then changes nothing. They bypass the tenant filter and guard, so load the order
 * first.
 */
public interface PurchaseOrderRepository extends JpaRepository<PurchaseOrder, String> {

    boolean existsBySupplierId(String supplierId);

    @Modifying(flushAutomatically = true)
    @Query("update PurchaseOrder o set o.status = com.aquagrow.warehouse.model.OrderStatus.CONFIRMED, "
            + "o.confirmationDate = :now "
            + "where o.id = :id and o.status = com.aquagrow.warehouse.model.OrderStatus.PENDING")
    int markConfirmed(@Param("id") String id, @Param("now") Instant now);

    @Modifying(flushAutomatically = true)
    @Query("update PurchaseOrder o set o.status = com.aquagrow.warehouse.model.OrderStatus.RECEIVED, "
            + "o.receivedDate = :now "
            + "where o.id = :id and o.status in (com.aquagrow.warehouse.model.OrderStatus.PENDING, "
            + "com.aquagrow.warehouse.model.OrderStatus.CONFIRMED)")
    int markReceived(@Param("id") String id, @Param("now") Instant now);

    @Modifying(flushAutomatically = true)
    @Query("update PurchaseOrder o set o.status = com.aquagrow.warehouse.model.OrderStatus.CANCELLED "
            + "where o.id = :id and o.status in (com.aquagrow.warehouse.model.OrderStatus.PENDING, "
            + "com.aquagrow.warehouse.model.OrderStatus.CONFIRMED)")
    int markCancelled(@Param("id") String id);

    @Modifying(flushAutomatically = true)
    @Query("update PurchaseOrder o set o.paymentStatus = :status where o.id = :id")
    int markPayment(@Param("id") String id, @Param("status") PaymentStatus status);
}
