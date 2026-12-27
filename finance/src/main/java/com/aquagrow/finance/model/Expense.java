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
 * A cost of the farm. It is never deleted, and its amount and date never change: a correction adds a reversal, which
 * is this expense again with the amount negated, and a replacement.
 */
@Entity
@Table(name = "expenses")
@Filter(name = "tenantFilter", condition = "tenant_id = :tenantId")
@EntityListeners(TenantGuardListener.class)
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class Expense implements TenantOwned {

    @Id
    @Builder.Default
    private String id = UUID.randomUUID().toString();

    @Column(name = "tenant_id", nullable = false)
    private String tenantId;

    /** The day the cost belongs to, which decides its month. Later than today for a commitment such as a lease. */
    @Column(name = "expense_date", nullable = false)
    private LocalDate date;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private ExpenseType type;

    private String detail;

    @Column(nullable = false, precision = 14, scale = 2)
    private BigDecimal amount;

    @Column(columnDefinition = "text")
    private String description;

    private String payee;

    /** A batch of the farm app, with its name at the time. None for the whole farm, or a name alone from a CSV file. */
    @Column(name = "batch_id")
    private String batchId;

    @Column(name = "batch_name")
    private String batchName;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private ExpenseSource source;

    /** The record that made it, such as a lease instalment. */
    @Column(name = "source_id")
    private String sourceId;

    /** The part settled by keeping back an advance, which is not a payment. */
    @Column(name = "recovered_amount", nullable = false, precision = 14, scale = 2)
    private BigDecimal recoveredAmount;

    /** On a reversal: the expense it takes back. */
    @Column(name = "reversal_of")
    private String reversalOf;

    /** On an expense that was corrected or cancelled: its reversal. */
    @Column(name = "reversed_by_id")
    private String reversedById;

    /** On a replacement: the expense it corrects. */
    @Column(name = "replaces_id")
    private String replacesId;

    /** Why it was reversed or replaced. */
    @Column(length = 500)
    private String reason;

    @Column(name = "needs_review", nullable = false)
    private boolean needsReview;

    /** The three labels it had in the farm app. */
    @Column(name = "legacy_macro")
    private String legacyMacro;

    @Column(name = "legacy_category")
    private String legacyCategory;

    @Column(name = "legacy_sub_type")
    private String legacySubType;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "created_by")
    private String createdBy;

    /** Also tells Spring Data that an expense without one is new, though its id is already assigned. */
    @Version
    private Long version;

    /** Counts in the totals: neither taken back nor a reversal. */
    public boolean isLive() {
        return reversalOf == null && reversedById == null;
    }
}
