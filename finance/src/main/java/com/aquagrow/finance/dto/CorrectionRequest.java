package com.aquagrow.finance.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/** The whole expense as it should have been, and why. */
public record CorrectionRequest(@NotNull @Valid ExpenseRequest expense, @NotBlank String reason) {
}
