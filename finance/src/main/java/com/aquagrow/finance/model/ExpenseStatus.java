package com.aquagrow.finance.model;

import java.math.BigDecimal;
import java.time.LocalDate;

/** Worked out from the expense and its payments, never stored. The list's filter repeats these rules in SQL. */
public enum ExpenseStatus {
    UNPAID, PART_PAID, PAID,
    /** Dated after today, and not fully paid. */
    UPCOMING,
    /** Corrected or cancelled, or a reversal itself. */
    CANCELLED;

    public static ExpenseStatus of(Expense e, BigDecimal settled, LocalDate today) {
        if (!e.isLive()) {
            return CANCELLED;
        }
        if (settled.compareTo(e.getAmount()) == 0) {
            return PAID;
        }
        if (e.getDate().isAfter(today)) {
            return UPCOMING;
        }
        return settled.signum() == 0 ? UNPAID : PART_PAID;
    }
}
