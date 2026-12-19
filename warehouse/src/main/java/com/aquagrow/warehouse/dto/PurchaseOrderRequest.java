package com.aquagrow.warehouse.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

public record PurchaseOrderRequest(
        @NotBlank @Size(max = 255) String supplierId,
        @NotBlank @Size(max = 255) String feedType,
        @NotNull BigDecimal quantity,
        @NotNull BigDecimal pricePerKg,
        @Size(max = 1000) String notes) {
}
