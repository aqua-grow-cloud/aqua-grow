package com.aquagrow.finance.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;

public record WriteOffRequest(@NotNull BigDecimal amount, @NotBlank String reason) {
}
