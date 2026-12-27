package com.aquagrow.finance.service;

import com.aquagrow.finance.exception.BusinessException;

import java.math.BigDecimal;

/** Amounts in rupees with at most two decimals. */
final class Money {

    static final BigDecimal ZERO = BigDecimal.ZERO.setScale(2);

    /** What {@code numeric(14,2)} holds. */
    private static final BigDecimal LIMIT = new BigDecimal("1000000000000");

    private Money() {
    }

    /** The amount with exactly two decimals. More are refused, never rounded. */
    static BigDecimal exact(BigDecimal amount) {
        if (amount == null) {
            throw new BusinessException("An amount is needed");
        }
        // Compared before any scaling, so that 1e999999999 is not written out in full
        if (amount.abs().compareTo(LIMIT) >= 0) {
            throw new BusinessException("The amount is too large");
        }
        if (amount.stripTrailingZeros().scale() > 2) {
            throw new BusinessException("An amount can have at most two decimals");
        }
        return amount.setScale(2);
    }

    static BigDecimal positive(BigDecimal amount) {
        BigDecimal exact = exact(amount);
        if (exact.signum() <= 0) {
            throw new BusinessException("The amount must be more than zero");
        }
        return exact;
    }

    static BigDecimal notNegative(BigDecimal amount) {
        BigDecimal exact = exact(amount);
        if (exact.signum() < 0) {
            throw new BusinessException("The amount cannot be less than zero");
        }
        return exact;
    }

    /** Whether {@code part} lies between nothing and the whole, on the whole's side of zero. */
    static boolean isPartOf(BigDecimal part, BigDecimal whole) {
        return part.signum() == 0
                || part.signum() == whole.signum() && part.abs().compareTo(whole.abs()) <= 0;
    }
}
