package com.aquagrow.finance.dto;

import com.aquagrow.finance.model.Expense;
import com.aquagrow.finance.model.ExpenseType;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

/** One step in an expense's life: as first entered, its reversal, or its replacement. */
public record HistoryEntry(String id, Kind kind, LocalDate date, ExpenseType type, BigDecimal amount,
                           String description, String reason, Instant createdAt, String createdBy) {

    public enum Kind { ORIGINAL, REVERSAL, REPLACEMENT }

    public static HistoryEntry of(Expense e) {
        Kind kind = e.getReversalOf() != null ? Kind.REVERSAL
                : e.getReplacesId() != null ? Kind.REPLACEMENT : Kind.ORIGINAL;
        return new HistoryEntry(e.getId(), kind, e.getDate(), e.getType(), e.getAmount(), e.getDescription(),
                e.getReason(), e.getCreatedAt(), e.getCreatedBy());
    }
}
