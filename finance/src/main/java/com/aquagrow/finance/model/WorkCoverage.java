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

import java.time.YearMonth;
import java.util.UUID;

/** A month of a worker that a pay slip or a bill pays for. There can be one, so nobody is paid twice. It is removed when
 * that slip or bill is cancelled. */
@Entity
@Table(name = "work_coverage")
@Filter(name = "tenantFilter", condition = "tenant_id = :tenantId")
@EntityListeners(TenantGuardListener.class)
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class WorkCoverage implements TenantOwned {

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

    /** The pay slip or bill. */
    @Column(name = "source_id", nullable = false)
    private String sourceId;


    /** Also tells Spring Data that a record without one is new, though its id is already assigned. */
    @Version
    private Long version;
}
