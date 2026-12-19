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
import lombok.ToString;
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
 * A batch's access to daily feed: what it asked for and what the operator approved. A company record
 * ({@code tenantId} = the company) that also names the account that asked, the only one that may collect, use or
 * close its token.
 *
 * It changes only under a row lock ({@code AccessService}), so that approving, revoking and closing cannot race.
 */
@Entity
@Table(name = "feed_access")
@Filter(name = "tenantFilter", condition = "tenant_id = :tenantId")
@EntityListeners(TenantGuardListener.class)
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class FeedAccess implements TenantOwned {

    @Id
    @Builder.Default
    private String id = UUID.randomUUID().toString();

    /** The company. */
    @Column(name = "tenant_id", nullable = false)
    private String tenantId;

    /** The account (tenant) that asked: the company itself or one of its branches. */
    @Column(name = "account_id", nullable = false)
    private String accountId;

    @Column(name = "batch_id", nullable = false)
    private String batchId;

    @Column(name = "batch_name", nullable = false)
    private String batchName;

    @JdbcTypeCode(SqlTypes.ARRAY)
    @Column(name = "pond_names", nullable = false)
    @Builder.Default
    private List<String> pondNames = new ArrayList<>();

    @JdbcTypeCode(SqlTypes.ARRAY)
    @Column(name = "requested_feed_types", nullable = false)
    @Builder.Default
    private List<String> requestedFeedTypes = new ArrayList<>();

    /** In kg. */
    @Column(name = "expected_kg_per_day", nullable = false, precision = 14, scale = 3)
    private BigDecimal expectedKgPerDay;

    @Column(name = "requested_from", nullable = false)
    private LocalDate requestedFrom;

    @Column(name = "requested_to", nullable = false)
    private LocalDate requestedTo;

    /** What the operator approved; empty until then. */
    @JdbcTypeCode(SqlTypes.ARRAY)
    @Column(name = "feed_types", nullable = false)
    @Builder.Default
    private List<String> feedTypes = new ArrayList<>();

    /** The most all draws for one feeding date may take together, in kg. Set on approval. */
    @Column(name = "max_kg_per_day", precision = 14, scale = 3)
    private BigDecimal maxKgPerDay;

    @Column(name = "valid_from")
    private LocalDate validFrom;

    @Column(name = "valid_to")
    private LocalDate validTo;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    @Builder.Default
    private AccessStatus status = AccessStatus.PENDING;

    /** SHA-256 of the token last collected, in hex. The token itself is never stored. */
    @Column(name = "token_hash", length = 64)
    @ToString.Exclude
    private String tokenHash;

    @Column(name = "token_issued_at")
    private Instant tokenIssuedAt;

    @Column(name = "created_at", nullable = false)
    @Builder.Default
    private Instant createdAt = Instant.now();

    /** When it was approved, rejected, revoked or closed. */
    @Column(name = "decided_at")
    private Instant decidedAt;

    @Version
    private Long version;

    /** Approved, but its last valid date is before {@code today}. */
    public boolean isExpiredOn(LocalDate today) {
        return status == AccessStatus.APPROVED && validTo != null && validTo.isBefore(today);
    }
}
