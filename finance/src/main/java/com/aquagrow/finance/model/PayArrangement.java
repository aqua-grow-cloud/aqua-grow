package com.aquagrow.finance.model;

import com.aquagrow.finance.security.TenantGuardListener;
import com.aquagrow.finance.security.TenantOwned;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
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

import java.time.Instant;
import java.time.YearMonth;
import java.util.UUID;

/** How a worker is paid from a month on, until the next arrangement. Without any, directly. */
@Entity
@Table(name = "pay_arrangements")
@Filter(name = "tenantFilter", condition = "tenant_id = :tenantId")
@EntityListeners(TenantGuardListener.class)
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PayArrangement implements TenantOwned {

    @Id
    @Builder.Default
    private String id = UUID.randomUUID().toString();

    @Column(name = "tenant_id", nullable = false)
    private String tenantId;

    @Column(name = "employee_id", nullable = false)
    private String employeeId;

    @Convert(converter = MonthConverter.class)
    @Column(name = "from_month", nullable = false)
    private YearMonth fromMonth;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private PayKind kind;

    /** Only for a worker paid through a service company. */
    @Column(name = "service_company_id")
    private String serviceCompanyId;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "created_by")
    private String createdBy;


    /** Also tells Spring Data that a record without one is new, though its id is already assigned. */
    @Version
    private Long version;
}
