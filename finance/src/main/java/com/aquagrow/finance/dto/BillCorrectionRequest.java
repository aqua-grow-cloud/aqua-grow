package com.aquagrow.finance.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/**
 * The whole bill as it should have been, and why.
 *
 * @param expenseId the bill's expense that was looked at, so that a correction made meanwhile is not undone
 */
public record BillCorrectionRequest(@NotBlank String expenseId, @NotNull @Valid ServiceBillRequest bill,
                                    @NotBlank String reason) {
}
