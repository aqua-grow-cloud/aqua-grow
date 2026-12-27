package com.aquagrow.finance.model;

import java.time.LocalDate;

/** Worked out from the lease's dates, never stored. */
public enum LeaseStatus {
    UPCOMING, RUNNING, ENDED;

    public static LeaseStatus of(Lease lease, LocalDate today) {
        if (lease.lastDay().isBefore(today)) {
            return ENDED;
        }
        return lease.getStartDate().isAfter(today) ? UPCOMING : RUNNING;
    }
}
