package com.aquagrow.finance.dto;

import java.math.BigDecimal;

/** The amounts of every sale in the list, all pages. */
public record SaleTotals(BigDecimal sold) {
}
