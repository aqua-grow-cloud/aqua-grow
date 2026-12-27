package com.aquagrow.finance.support;

import com.aquagrow.finance.model.ExpenseType;
import com.aquagrow.finance.service.ExpenseService.NewExpense;

import java.math.BigDecimal;
import java.time.LocalDate;

/** Expenses to enter in tests. */
public final class Expenses {

    private Expenses() {
    }

    public static NewExpense expense(ExpenseType type, LocalDate date, String amount) {
        return new NewExpense(date, type, null, amount == null ? null : new BigDecimal(amount), "Test " + type, null,
                null, null);
    }

    public static NewExpense inBatch(NewExpense e, String batchId) {
        return new NewExpense(e.date(), e.type(), e.detail(), e.amount(), e.description(), e.payee(), batchId,
                "Batch " + batchId);
    }
}
