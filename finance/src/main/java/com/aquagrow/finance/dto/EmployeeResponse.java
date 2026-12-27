package com.aquagrow.finance.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * @param leftOn         the last day of work, if it is known
 * @param advanceBalance what the worker still owes the farm
 * @param arrangements   how they are paid, the earliest first; directly before the first one
 * @param version        sent back with a change, so that it does not undo someone else's
 */
public record EmployeeResponse(String id, String name, String role, BigDecimal monthlySalary, LocalDate joinedOn,
                               LocalDate leftOn, String whatsappNumber, BigDecimal advanceBalance,
                               List<ArrangementResponse> arrangements, long version) {
}
