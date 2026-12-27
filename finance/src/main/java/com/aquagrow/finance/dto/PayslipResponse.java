package com.aquagrow.finance.dto;

import java.math.BigDecimal;
import java.time.YearMonth;

/** @param expense what it cost and what is paid; cancelled with the slip */
public record PayslipResponse(String id, String employeeId, String employeeName, YearMonth month, BigDecimal base,
                              BigDecimal bonus, BigDecimal recovered, ExpenseResponse expense) {
}
