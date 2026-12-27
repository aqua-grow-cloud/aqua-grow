package com.aquagrow.finance.dto;

import com.aquagrow.finance.model.PaymentMethod;
import com.aquagrow.finance.service.ExpenseService.NewPayment;
import jakarta.validation.constraints.NotNull;

import java.time.LocalDate;

/** When and how something was paid, where the amount follows from the rest. */
public record PaidRequest(@NotNull LocalDate date, @NotNull PaymentMethod method) {

    public NewPayment toNewPayment() {
        return new NewPayment(date, method, null);
    }
}
