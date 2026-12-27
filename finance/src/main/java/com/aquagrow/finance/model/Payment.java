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

/**
 * Money handed over for an expense. Never deleted: a mistake is taken back by a reversal, the same payment with the
 * amount negated. When its expense is corrected, a payment moves to the replacement.
 */
@Entity
@Table(name = "payments")
@Filter(name = "tenantFilter", condition = "tenant_id = :tenantId")
@EntityListeners(TenantGuardListener.class)
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class Payment implements TenantOwned {

    @Id
    @Builder.Default
    private String id = UUID.randomUUID().toString();

    @Column(name = "tenant_id", nullable = false)
    private String tenantId;

    @Column(name = "expense_id", nullable = false)
    private String expenseId;

    @Column(name = "payment_date", nullable = false)
    private LocalDate date;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private PaymentMethod method;

    @Column(nullable = false, precision = 14, scale = 2)
    private BigDecimal amount;

    /** On a reversal: the payment it takes back. */
    @Column(name = "reversal_of")
    private String reversalOf;

    /** On a payment that was reversed: its reversal. */
    @Column(name = "reversed_by_id")
    private String reversedById;

    /** On a reversal: why. */
    @Column(length = 500)
    private String reason;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "created_by")
    private String createdBy;

    @Version
    private Long version;
}
