package com.aquagrow.finance.dto;

import java.math.BigDecimal;
import java.time.YearMonth;

/**
 * @param coversMonth no more once it is cancelled: the month can then be paid again
 * @param expense what it cost and what is paid; cancelled with the slip. None for a slip copied from the farm app: its
 *                cost is among the copied expenses, which do not say whose pay they are
 */
public record PayslipResponse(String id, String employeeId, String employeeName, YearMonth month, BigDecimal base,
                              BigDecimal bonus, BigDecimal recovered, boolean coversMonth,
                              ExpenseResponse expense) {
}
