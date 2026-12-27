package com.aquagrow.finance.dto;

import com.aquagrow.finance.model.Expense;
import com.aquagrow.finance.model.ExpenseSource;
import com.aquagrow.finance.model.ExpenseType;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

/**
 * @param settled what is paid, or covered by a recovered advance
 * @param due     the rest of the amount
 */
public record ExpenseResponse(String id, LocalDate date, ExpenseType type, String detail, BigDecimal amount,
                              BigDecimal settled, BigDecimal due, String description, String payee, String batchId,
                              String batchName, ExpenseSource source, String sourceId, boolean needsReview,
                              String legacyMacro, String legacyCategory, String legacySubType, Instant createdAt,
                              String createdBy) {

    public static ExpenseResponse of(Expense e) {
        BigDecimal settled = e.getRecoveredAmount();
        return new ExpenseResponse(e.getId(), e.getDate(), e.getType(), e.getDetail(), e.getAmount(), settled,
                e.getAmount().subtract(settled), e.getDescription(), e.getPayee(), e.getBatchId(), e.getBatchName(),
                e.getSource(), e.getSourceId(), e.isNeedsReview(), e.getLegacyMacro(), e.getLegacyCategory(),
                e.getLegacySubType(), e.getCreatedAt(), e.getCreatedBy());
    }
}
