package com.aquagrow.warehouse.model;

import com.aquagrow.warehouse.security.TenantGuardListener;
import com.aquagrow.warehouse.security.TenantOwned;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.Filter;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Feed bought from a supplier. An operator record.
 *
 * The statuses change only through the conditional updates of {@code PurchaseOrderRepository}, so that two
 * requests for one order cannot both take effect.
 */
@Entity
@Table(name = "purchase_orders")
@Filter(name = "tenantFilter", condition = "tenant_id = :tenantId")
@EntityListeners(TenantGuardListener.class)
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PurchaseOrder implements TenantOwned {

    @Id
    @Builder.Default
    private String id = UUID.randomUUID().toString();

    @Column(name = "tenant_id", nullable = false)
    private String tenantId;

    @Column(name = "supplier_id", nullable = false)
    private String supplierId;

    @Column(name = "feed_type", nullable = false)
    private String feedType;

    /** In kg. */
    @Column(nullable = false, precision = 14, scale = 3)
    private BigDecimal quantity;

    /** Null only on orders copied from the api, which recorded none. */
    @Column(name = "price_per_kg", precision = 12, scale = 2)
    private BigDecimal pricePerKg;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    @Builder.Default
    private OrderStatus status = OrderStatus.PENDING;

    @Enumerated(EnumType.STRING)
    @Column(name = "payment_status", nullable = false, length = 20)
    @Builder.Default
    private PaymentStatus paymentStatus = PaymentStatus.UNPAID;

    @Column(name = "order_date", nullable = false)
    @Builder.Default
    private Instant orderDate = Instant.now();

    @Column(name = "confirmation_date")
    private Instant confirmationDate;

    @Column(name = "received_date")
    private Instant receivedDate;

    @Column(length = 1000)
    private String notes;

    /** Tells Spring Data that an order without one is new, though its id is already assigned. */
    @Version
    private Long version;
}
