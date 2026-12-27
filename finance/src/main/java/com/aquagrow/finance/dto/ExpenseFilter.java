package com.aquagrow.finance.dto;

import com.aquagrow.finance.model.ExpenseSource;
import com.aquagrow.finance.model.ExpenseStatus;
import com.aquagrow.finance.model.ExpenseType;

import java.time.LocalDate;

/** What the list shows. An absent value does not restrict it, except that cancelled expenses must be asked for. */
public record ExpenseFilter(LocalDate from, LocalDate to, String batchId, ExpenseType type, ExpenseStatus status,
                            Boolean needsReview, ExpenseSource source) {
}
