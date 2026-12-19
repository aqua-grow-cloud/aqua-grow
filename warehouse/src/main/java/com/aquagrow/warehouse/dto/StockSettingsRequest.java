package com.aquagrow.warehouse.dto;

import java.math.BigDecimal;

/** Replaces both; a field left out clears it. */
public record StockSettingsRequest(BigDecimal sellingPrice, BigDecimal threshold) {
}
