package com.aquagrow.finance.dto;

import java.math.BigDecimal;

/**
 * @param sold     by harvest date within the period
 * @param received by payment date within the period
 * @param owed     for harvests of every date
 */
public record SaleSummary(BigDecimal sold, BigDecimal received, BigDecimal owed) {
}
