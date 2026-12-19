package com.aquagrow.warehouse.model;

import com.aquagrow.warehouse.security.TenantGuardListener;
import com.aquagrow.warehouse.security.TenantOwned;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.Filter;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Stock of one feed type held for one company. A company record ({@code tenantId} = the company).
 *
 * Draws take from it first, and returns refill it. It changes only under the stock item's row lock
 * ({@code ReservationService}), so that all reservations of an item together never exceed its stock.
 */
@Entity
@Table(name = "reservations")
@Filter(name = "tenantFilter", condition = "tenant_id = :tenantId")
@EntityListeners(TenantGuardListener.class)
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class Reservation implements TenantOwned {

    @Id
    @Builder.Default
    private String id = UUID.randomUUID().toString();

    /** The company. */
    @Column(name = "tenant_id", nullable = false)
    private String tenantId;

    @Column(name = "stock_item_id", nullable = false)
    private String stockItemId;

    @Builder.Default
    @Column(name = "reserved_kg", nullable = false, precision = 14, scale = 3)
    private BigDecimal reservedKg = BigDecimal.ZERO.setScale(3);

    @Version
    private Long version;
}
