package com.aquagrow.finance.dto;

import java.math.BigDecimal;

/** Sums from the database, where a sum of nothing is null. */
public record Totals(BigDecimal amount, BigDecimal recovered) {

    public Totals {
        amount = orZero(amount);
        recovered = orZero(recovered);
    }

    private static BigDecimal orZero(BigDecimal sum) {
        return sum == null ? BigDecimal.ZERO.setScale(2) : sum;
    }
}
