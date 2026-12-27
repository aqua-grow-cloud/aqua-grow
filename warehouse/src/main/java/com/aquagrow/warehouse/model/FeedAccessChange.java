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
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * A farm's request to extend or widen an approved access, kept as history. A company record ({@code tenantId} = the
 * company) that names the account that holds the access.
 *
 * It changes only under its access's row lock ({@code AccessChangeService}). At most one per access is pending, which
 * a partial unique index also ensures.
 */
@Entity
@Table(name = "feed_access_changes")
@Filter(name = "tenantFilter", condition = "tenant_id = :tenantId")
@EntityListeners(TenantGuardListener.class)
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class FeedAccessChange implements TenantOwned {

    @Id
    @Builder.Default
    private String id = UUID.randomUUID().toString();

    /** The company. */
    @Column(name = "tenant_id", nullable = false)
    private String tenantId;

    @Column(name = "account_id", nullable = false)
    private String accountId;

    @Column(name = "access_id", nullable = false)
    private String accessId;

    /** The access when the change was approved or declined; null until then. */
    @JdbcTypeCode(SqlTypes.ARRAY)
    @Column(name = "previous_feed_types")
    private List<String> previousFeedTypes;

    @Column(name = "previous_max_kg_per_day", precision = 14, scale = 3)
    private BigDecimal previousMaxKgPerDay;

    @Column(name = "previous_valid_to")
    private LocalDate previousValidTo;

    /** What the farm asked for. */
    @JdbcTypeCode(SqlTypes.ARRAY)
    @Column(name = "asked_feed_types", nullable = false)
    private List<String> askedFeedTypes;

    @Column(name = "asked_max_kg_per_day", nullable = false, precision = 14, scale = 3)
    private BigDecimal askedMaxKgPerDay;

    @Column(name = "asked_valid_to", nullable = false)
    private LocalDate askedValidTo;

    /** What the operator approved; null otherwise. */
    @JdbcTypeCode(SqlTypes.ARRAY)
    @Column(name = "granted_feed_types")
    private List<String> grantedFeedTypes;

    @Column(name = "granted_max_kg_per_day", precision = 14, scale = 3)
    private BigDecimal grantedMaxKgPerDay;

    @Column(name = "granted_valid_to")
    private LocalDate grantedValidTo;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    @Builder.Default
    private AccessChangeStatus status = AccessChangeStatus.PENDING;

    @Column(name = "created_at", nullable = false)
    @Builder.Default
    private Instant createdAt = Instant.now();

    /** When it stopped being pending. */
    @Column(name = "decided_at")
    private Instant decidedAt;

    @Version
    private Long version;
}
