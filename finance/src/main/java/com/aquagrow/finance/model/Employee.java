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

/** Someone who works for the farm, paid directly or through a service company. */
@Entity
@Table(name = "employees")
@Filter(name = "tenantFilter", condition = "tenant_id = :tenantId")
@EntityListeners(TenantGuardListener.class)
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class Employee implements TenantOwned {

    @Id
    @Builder.Default
    private String id = UUID.randomUUID().toString();

    @Column(name = "tenant_id", nullable = false)
    private String tenantId;

    @Column(nullable = false)
    private String name;

    private String role;

    /** What a month usually pays. The pay run can differ. */
    @Column(name = "monthly_salary", nullable = false, precision = 14, scale = 2)
    private BigDecimal monthlySalary;

    @Column(name = "joined_on")
    private LocalDate joinedOn;

    /** The last day of work, if it is known. The month it falls in is still paid. */
    @Column(name = "left_on")
    private LocalDate leftOn;

    @Column(name = "whatsapp_number")
    private String whatsappNumber;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "created_by")
    private String createdBy;


    /** Also tells Spring Data that a record without one is new, though its id is already assigned. */
    @Version
    private Long version;
}
