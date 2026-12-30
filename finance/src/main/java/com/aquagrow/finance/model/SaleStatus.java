package com.aquagrow.finance.model;

import java.math.BigDecimal;

/** Worked out from what a harvest is worth and what is paid for it, never stored. */
public enum SaleStatus {
    UNPAID, PART_PAID, PAID,
    /** More is paid than the harvest is now worth. */
    OVERPAID;

    public static SaleStatus of(BigDecimal amount, BigDecimal paid) {
        int beyond = paid.compareTo(amount);
        if (beyond == 0) {
            return PAID;
        }
        if (beyond > 0) {
            return OVERPAID;
        }
        return paid.signum() == 0 ? UNPAID : PART_PAID;
    }

    /** Money is still owed. */
    public boolean isOpen() {
        return this == UNPAID || this == PART_PAID;
    }
}
