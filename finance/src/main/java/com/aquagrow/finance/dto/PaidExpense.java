package com.aquagrow.finance.dto;

import com.aquagrow.finance.model.Expense;

import java.math.BigDecimal;

/** An expense with the sum of its payments. */
public record PaidExpense(Expense expense, BigDecimal paid) {
}
