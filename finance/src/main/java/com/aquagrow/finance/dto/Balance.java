package com.aquagrow.finance.dto;

import java.math.BigDecimal;

/** What one worker owes the farm. */
public record Balance(String employeeId, BigDecimal amount) {
}
