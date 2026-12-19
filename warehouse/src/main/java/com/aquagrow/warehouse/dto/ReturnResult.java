package com.aquagrow.warehouse.dto;

import java.math.BigDecimal;

/**
 * @param kg          returned now
 * @param remainingKg what of the issue can still be returned
 */
public record ReturnResult(String issueId, BigDecimal kg, BigDecimal remainingKg) {
}
