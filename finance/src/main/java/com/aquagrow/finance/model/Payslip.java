package com.aquagrow.finance.model;

import com.aquagrow.finance.security.TenantGuardListener;
import com.aquagrow.finance.security.TenantOwned;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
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
import java.time.YearMonth;
import java.util.UUID;

/** One month of a worker who is paid directly. What it costs and what is paid is in the expense it made, which has this
 * id as its source; one copied from the farm app made none. It never changes: a wrong one is cancelled and the month
 * paid again. */
@Entity
@Table(name = "payslips")
@Filter(name = "tenantFilter", condition = "tenant_id = :tenantId")
@EntityListeners(TenantGuardListener.class)
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class Payslip implements TenantOwned {

    @Id
    @Builder.Default
    private String id = UUID.randomUUID().toString();

    @Column(name = "tenant_id", nullable = false)
    private String tenantId;

    @Column(name = "employee_id", nullable = false)
    private String employeeId;

    @Convert(converter = MonthConverter.class)
    @Column(name = "month", nullable = false)
    private YearMonth month;

    @Column(nullable = false, precision = 14, scale = 2)
    private BigDecimal base;

    @Column(nullable = false, precision = 14, scale = 2)
    private BigDecimal bonus;

    /** The part of the pay kept back for an advance. */
    @Column(nullable = false, precision = 14, scale = 2)
    private BigDecimal recovered;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "created_by")
    private String createdBy;


    /** Also tells Spring Data that a record without one is new, though its id is already assigned. */
    @Version
    private Long version;
}
