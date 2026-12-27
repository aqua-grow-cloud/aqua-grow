package com.aquagrow.finance.dto;

import com.aquagrow.finance.model.Expense;
import com.aquagrow.finance.model.ExpenseSource;
import com.aquagrow.finance.model.ExpenseStatus;
import com.aquagrow.finance.model.ExpenseType;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

/**
 * @param settled what is paid, or covered by a recovered advance
 * @param due     the rest of the amount
 */
public record ExpenseResponse(String id, LocalDate date, ExpenseType type, String detail, BigDecimal amount,
                              BigDecimal settled, BigDecimal due, ExpenseStatus status, String description,
                              String payee, String batchId, String batchName, ExpenseSource source, String sourceId,
                              boolean needsReview, String legacyMacro, String legacyCategory, String legacySubType,
                              Instant createdAt, String createdBy) {

    public static ExpenseResponse of(Expense e, BigDecimal paid, LocalDate today) {
        BigDecimal settled = e.getRecoveredAmount().add(paid);
        return new ExpenseResponse(e.getId(), e.getDate(), e.getType(), e.getDetail(), e.getAmount(), settled,
                e.getAmount().subtract(settled), ExpenseStatus.of(e, settled, today), e.getDescription(),
                e.getPayee(), e.getBatchId(), e.getBatchName(), e.getSource(), e.getSourceId(), e.isNeedsReview(),
                e.getLegacyMacro(), e.getLegacyCategory(), e.getLegacySubType(), e.getCreatedAt(), e.getCreatedBy());
    }
}
