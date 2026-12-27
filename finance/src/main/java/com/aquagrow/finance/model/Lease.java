package com.aquagrow.finance.model;

import com.aquagrow.finance.security.TenantGuardListener;
import com.aquagrow.finance.security.TenantOwned;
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
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/** Ponds the farm rents. What it costs is in the expenses of its instalments, so the two cannot disagree. */
@Entity
@Table(name = "leases")
@Filter(name = "tenantFilter", condition = "tenant_id = :tenantId")
@EntityListeners(TenantGuardListener.class)
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class Lease implements TenantOwned {

    @Id
    @Builder.Default
    private String id = UUID.randomUUID().toString();

    @Column(name = "tenant_id", nullable = false)
    private String tenantId;

    /** Who the ponds are rented from. */
    @Column(nullable = false)
    private String owner;

    @Column(nullable = false, precision = 10, scale = 3)
    private BigDecimal acres;

    /** For a year. None if one sum was agreed for the whole lease. */
    @Column(name = "rate_per_acre", precision = 14, scale = 2)
    private BigDecimal ratePerAcre;

    @Column(name = "start_date", nullable = false)
    private LocalDate startDate;

    /** The last day, as first agreed. */
    @Column(name = "end_date", nullable = false)
    private LocalDate endDate;

    /** The last day of a lease that was ended early. */
    @Column(name = "ended_on")
    private LocalDate endedOn;

    @Column(name = "end_reason", length = 500)
    private String endReason;

    @Column(name = "ended_at")
    private Instant endedAt;

    @Column(name = "ended_by")
    private String endedBy;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "created_by")
    private String createdBy;

    /** Also tells Spring Data that a record without one is new, though its id is already assigned. */
    @Version
    private Long version;

    /** The last day it really runs. */
    public LocalDate lastDay() {
        return endedOn == null ? endDate : endedOn;
    }
}
