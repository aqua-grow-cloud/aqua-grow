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
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Feed issued to a company for one feeding date. A company record ({@code tenantId} = the company) that names the
 * account and access it was drawn under.
 *
 * It changes only under its access's row lock ({@code DrawService}): returns, replacements and cancellations.
 */
@Entity
@Table(name = "feed_issues")
@Filter(name = "tenantFilter", condition = "tenant_id = :tenantId")
@EntityListeners(TenantGuardListener.class)
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class FeedIssue implements TenantOwned {

    @Id
    @Builder.Default
    private String id = UUID.randomUUID().toString();

    /** The company. */
    @Column(name = "tenant_id", nullable = false)
    private String tenantId;

    /** The account that drew it, the only one that may return it. */
    @Column(name = "account_id", nullable = false)
    private String accountId;

    @Column(name = "access_id", nullable = false)
    private String accessId;

    @Column(name = "batch_id", nullable = false)
    private String batchId;

    @Column(name = "batch_name", nullable = false)
    private String batchName;

    @JdbcTypeCode(SqlTypes.ARRAY)
    @Column(name = "pond_names", nullable = false)
    @Builder.Default
    private List<String> pondNames = new ArrayList<>();

    @Column(name = "stock_item_id", nullable = false)
    private String stockItemId;

    /** As the stock item spells it. */
    @Column(name = "feed_type", nullable = false)
    private String feedType;

    @Column(name = "feeding_date", nullable = false)
    private LocalDate feedingDate;

    @Column(nullable = false, precision = 14, scale = 3)
    private BigDecimal kg;

    /** The part of {@link #kg} taken from the company's reservation; a return refills it last. */
    @Column(name = "from_reserved_kg", nullable = false, precision = 14, scale = 3)
    private BigDecimal fromReservedKg;

    @Builder.Default
    @Column(name = "returned_kg", nullable = false, precision = 14, scale = 3)
    private BigDecimal returnedKg = BigDecimal.ZERO.setScale(3);

    @Column(name = "price_per_kg", nullable = false, precision = 12, scale = 2)
    private BigDecimal pricePerKg;

    /** The draw that made it. */
    @Column(name = "draw_id", nullable = false)
    private String drawId;

    /** The draw that replaced it, which returned {@link #replacedKg}; cancelling that draw restores it. */
    @Column(name = "replaced_by_draw_id")
    private String replacedByDrawId;

    @Column(name = "replaced_kg", precision = 14, scale = 3)
    private BigDecimal replacedKg;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Version
    private Long version;

    /** What can still be returned. */
    public BigDecimal remainingKg() {
        return kg.subtract(returnedKg);
    }

    /**
     * How much of a return of {@code kg}, made when {@code returnedBefore} had already been returned, goes back to
     * the reservation. The shared part is returned first and the reserved part last, so that returning everything
     * puts each kilogram back where it came from.
     */
    public BigDecimal reservedPartOfReturn(BigDecimal returnedBefore, BigDecimal kgReturned) {
        BigDecimal shared = kg.subtract(fromReservedKg);
        BigDecimal sharedLeft = shared.subtract(returnedBefore.min(shared));
        return kgReturned.subtract(kgReturned.min(sharedLeft));
    }
}
