package com.aquagrow.finance.dto;

import com.aquagrow.finance.model.PaymentMethod;
import com.aquagrow.finance.service.ExpenseService.NewPayment;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;
import java.time.LocalDate;

public record PaymentRequest(@NotNull LocalDate date, @NotNull PaymentMethod method, @NotNull BigDecimal amount) {

    public NewPayment toNewPayment() {
        return new NewPayment(date, method, amount);
    }
}
