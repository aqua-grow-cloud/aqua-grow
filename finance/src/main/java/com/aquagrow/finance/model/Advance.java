package com.aquagrow.finance.model;

import com.aquagrow.finance.security.TenantGuardListener;
import com.aquagrow.finance.security.TenantOwned;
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

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/** A change to what a worker owes the farm: the balance is the sum of the amounts. Never deleted: a mistake is taken back
 * by a reversal. */
@Entity
@Table(name = "advances")
@Filter(name = "tenantFilter", condition = "tenant_id = :tenantId")
@EntityListeners(TenantGuardListener.class)
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class Advance implements TenantOwned {

    @Id
    @Builder.Default
    private String id = UUID.randomUUID().toString();

    @Column(name = "tenant_id", nullable = false)
    private String tenantId;

    @Column(name = "employee_id", nullable = false)
    private String employeeId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private AdvanceKind kind;

    /** More than zero for money given, less than zero for money recovered or written off. */
    @Column(nullable = false, precision = 14, scale = 2)
    private BigDecimal amount;

    @Column(name = "advance_date", nullable = false)
    private LocalDate date;

    /** How the money was given. */
    @Enumerated(EnumType.STRING)
    @Column(length = 20)
    private PaymentMethod method;

    /** Part of an advance that the farm app already counted as an expense. */
    @Column(name = "pre_switchover", nullable = false)
    private boolean preSwitchover;

    /** On a recovery: the pay slip that kept the money back. */
    @Column(name = "payslip_id")
    private String payslipId;

    /** Why it was written off or taken back. */
    @Column(length = 500)
    private String reason;

    /** On a reversal: what it takes back. */
    @Column(name = "reversal_of")
    private String reversalOf;

    /** On an entry that was taken back: its reversal. */
    @Column(name = "reversed_by_id")
    private String reversedById;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "created_by")
    private String createdBy;


    /** Also tells Spring Data that a record without one is new, though its id is already assigned. */
    @Version
    private Long version;
}
