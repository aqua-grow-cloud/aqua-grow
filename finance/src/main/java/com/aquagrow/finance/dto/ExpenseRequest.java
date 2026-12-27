package com.aquagrow.finance.dto;

import com.aquagrow.finance.model.ExpenseType;
import com.aquagrow.finance.service.ExpenseService.NewExpense;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;
import java.time.LocalDate;

public record ExpenseRequest(@NotNull LocalDate date, @NotNull ExpenseType type, String detail,
                             @NotNull BigDecimal amount, String description, String payee, String batchId,
                             String batchName) {

    public NewExpense toNewExpense() {
        return new NewExpense(date, type, detail, amount, description, payee, batchId, batchName);
    }
}
