package com.aquagrow.finance.dto;

import java.math.BigDecimal;

/**
 * One worker in one month.
 *
 * @param companyId none for a worker paid directly
 * @param covered   whether a pay slip or a bill already pays for the month
 */
public record PayMonthLine(String employeeId, String name, String role, BigDecimal monthlySalary,
                           BigDecimal advanceBalance, String companyId, String companyName, boolean covered) {
}
