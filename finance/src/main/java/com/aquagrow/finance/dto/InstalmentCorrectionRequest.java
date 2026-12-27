package com.aquagrow.finance.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/**
 * The whole instalment as it should have been, and why.
 *
 * @param expenseId the instalment's expense that was looked at, so that a correction made meanwhile is not undone
 */
public record InstalmentCorrectionRequest(@NotBlank String expenseId,
                                          @NotNull @Valid InstalmentRequest instalment, @NotBlank String reason) {
}
