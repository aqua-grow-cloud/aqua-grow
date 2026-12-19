package com.aquagrow.warehouse.dto;

import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;

public record CompanyPriceRequest(@NotNull BigDecimal pricePerKg) {
}
