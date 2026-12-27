package com.aquagrow.finance.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.time.LocalDate;

/** @param end the lease's new last day */
public record EndLeaseRequest(@NotNull LocalDate end, @NotBlank String reason) {
}
