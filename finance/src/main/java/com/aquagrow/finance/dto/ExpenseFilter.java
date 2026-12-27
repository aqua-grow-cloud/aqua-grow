package com.aquagrow.finance.dto;

import com.aquagrow.finance.model.ExpenseType;

import java.time.LocalDate;

/** What the list shows. An absent value does not restrict it. */
public record ExpenseFilter(LocalDate from, LocalDate to, String batchId, ExpenseType type, Boolean needsReview) {
}
