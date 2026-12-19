package com.aquagrow.warehouse.model;

import com.aquagrow.warehouse.security.TenantGuardListener;
import com.aquagrow.warehouse.security.TenantOwned;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.Filter;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** One change to a stock item. History: written once and never changed. */
@Entity
@Table(name = "stock_movements")
@Filter(name = "tenantFilter", condition = "tenant_id = :tenantId")
@EntityListeners(TenantGuardListener.class)
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class StockMovement implements TenantOwned {

    @Id
    @Builder.Default
    private String id = UUID.randomUUID().toString();

    @Column(name = "tenant_id", nullable = false)
    private String tenantId;

    @Column(name = "stock_item_id", nullable = false)
    private String stockItemId;

    @Column(name = "feed_type", nullable = false)
    private String feedType;

    @Column(name = "delta_kg", nullable = false, precision = 14, scale = 3)
    private BigDecimal deltaKg;

    /** Stock on hand after this change. */
    @Column(name = "balance_kg", nullable = false, precision = 14, scale = 3)
    private BigDecimal balanceKg;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private MovementType type;

    /** The order or issue behind the change, or the reason for an adjustment. */
    @Column(length = 500)
    private String reference;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;
}
