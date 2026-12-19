package com.aquagrow.api.model;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;

/**
 * An account's last known standing with the feed warehouse, from {@code GET /api/me}. One row per account, so that
 * the tenant guard applies as everywhere else; the company it stands for is kept alongside.
 */
@Entity
@EntityListeners(com.aquagrow.api.security.TenantGuardListener.class)
@Table(name = "feed_company_statuses")
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@org.hibernate.annotations.Filter(name = "tenantFilter", condition = "tenant_id = :tenantId")
public class FeedCompanyStatus implements com.aquagrow.api.security.TenantOwned {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private String id;

    @Column(name = "tenant_id", nullable = false, unique = true)
    private String tenantId;

    @Column(name = "company_id", nullable = false)
    private String companyId;

    /** NOT_ENROLLED, ENROLLED, ACTIVE or SUSPENDED; null until the warehouse has answered once. */
    @Column(length = 32)
    private String status;

    /** Whether the last check reached the warehouse. */
    @Column(nullable = false)
    private boolean reachable;

    /** When the warehouse was last asked, answered or not. */
    @Column(name = "checked_at", nullable = false)
    private Instant checkedAt;
}
