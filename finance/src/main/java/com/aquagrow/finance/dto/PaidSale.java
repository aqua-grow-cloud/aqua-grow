package com.aquagrow.finance.dto;

import java.math.BigDecimal;

/** The sum of the payments for one harvest, reversals taken off. */
public record PaidSale(String harvestId, BigDecimal paid) {
}
