package com.aquagrow.warehouse.dto;

import java.math.BigDecimal;

/** Feed given back from an issue. */
public record ReturnRequest(BigDecimal kg) {
}
