package com.aquagrow.finance.contract;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * One harvest as finance sees it. Everything but the id and amount may be null.
 *
 * @param amount what it sold for, in rupees with two decimals; 0.00 if no value was entered
 */
public record HarvestSale(String id, LocalDate date, String buyer, String batchId, String pondId, Double weightKg,
                          BigDecimal amount) {
}
