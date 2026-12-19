package com.aquagrow.warehouse.model;

import com.aquagrow.warehouse.security.TenantGuardListener;
import com.aquagrow.warehouse.security.TenantOwned;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.Filter;

import java.math.BigDecimal;
import java.util.UUID;

/** The operator's stock of one feed type. */
@Entity
@Table(name = "stock_items")
@Filter(name = "tenantFilter", condition = "tenant_id = :tenantId")
@EntityListeners(TenantGuardListener.class)
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class StockItem implements TenantOwned {

    @Id
    @Builder.Default
    private String id = UUID.randomUUID().toString();

    @Column(name = "tenant_id", nullable = false)
    private String tenantId;

    /** As first spelled; {@link #feedKey} is what identifies it. */
    @Column(name = "feed_type", nullable = false)
    private String feedType;

    @Column(name = "feed_key", nullable = false, unique = true)
    private String feedKey;

    /** Changed only through {@code StockService.move}, which keeps the history. */
    @Setter(AccessLevel.NONE)
    @Builder.Default
    @Column(name = "on_hand_kg", nullable = false, precision = 14, scale = 3)
    private BigDecimal onHandKg = BigDecimal.ZERO.setScale(3);

    /** Per kg; null until the operator sets it. */
    @Column(name = "selling_price", precision = 12, scale = 2)
    private BigDecimal sellingPrice;

    @Column(precision = 14, scale = 3)
    private BigDecimal threshold;

    @Version
    private Long version;

    /** For {@code StockService.move} alone. */
    public void changeOnHand(BigDecimal deltaKg) {
        onHandKg = onHandKg.add(deltaKg);
    }
}
