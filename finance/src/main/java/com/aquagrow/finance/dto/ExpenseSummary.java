package com.aquagrow.finance.dto;

import java.math.BigDecimal;

/**
 * @param spent    expenses of the period, up to today
 * @param settled  the part of them that is paid, or covered by a recovered advance
 * @param due      the rest of them
 * @param upcoming expenses dated after today, whatever the period
 */
public record ExpenseSummary(BigDecimal spent, BigDecimal settled, BigDecimal due, BigDecimal upcoming) {
}
