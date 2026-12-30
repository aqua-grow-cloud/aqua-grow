package com.aquagrow.finance.dto;

import java.math.BigDecimal;

/**
 * The sums of every sale in the list, all pages.
 *
 * @param owed only what is still due: an overpaid sale lowers nobody else's debt
 */
public record SaleTotals(BigDecimal sold, BigDecimal paid, BigDecimal owed) {
}
