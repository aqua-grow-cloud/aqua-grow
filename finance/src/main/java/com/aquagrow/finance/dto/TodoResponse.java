package com.aquagrow.finance.dto;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;

/**
 * Something the farm still has to do. Only what belongs to its kind is set.
 *
 * @param ponds     the names of the ponds that are not rented for longer
 * @param endsOn    the lease's last day
 * @param companyId the company whose bill is missing
 * @param month     the month that is not billed or paid
 * @param workers   how many workers are not paid
 */
public record TodoResponse(Kind kind, String leaseId, List<String> ponds, LocalDate endsOn, String companyId,
                           String companyName, YearMonth month, Integer workers) {

    public enum Kind { LEASE_ENDING, BILL_MISSING, PAY_NOT_CONFIRMED }

    public static TodoResponse leaseEnding(String leaseId, List<String> ponds, LocalDate endsOn) {
        return new TodoResponse(Kind.LEASE_ENDING, leaseId, ponds, endsOn, null, null, null, null);
    }

    public static TodoResponse billMissing(String companyId, String companyName, YearMonth month) {
        return new TodoResponse(Kind.BILL_MISSING, null, null, null, companyId, companyName, month, null);
    }

    public static TodoResponse payNotConfirmed(YearMonth month, int workers) {
        return new TodoResponse(Kind.PAY_NOT_CONFIRMED, null, null, null, null, null, month, workers);
    }
}
