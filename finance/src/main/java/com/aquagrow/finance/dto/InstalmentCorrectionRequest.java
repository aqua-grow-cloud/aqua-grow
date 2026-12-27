package com.aquagrow.finance.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/** The whole instalment as it should have been, and why. */
public record InstalmentCorrectionRequest(@NotNull @Valid InstalmentRequest instalment, @NotBlank String reason) {
}
