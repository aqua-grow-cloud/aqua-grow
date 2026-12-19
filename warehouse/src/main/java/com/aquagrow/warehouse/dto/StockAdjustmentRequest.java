package com.aquagrow.warehouse.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

public record StockAdjustmentRequest(
        @NotBlank @Size(max = 255) String feedType,
        @NotNull BigDecimal deltaKg,
        @NotBlank @Size(max = 500) String reason) {
}
