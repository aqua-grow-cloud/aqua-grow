package com.aquagrow.finance.dto;

import java.math.BigDecimal;

public record BillLineResponse(String employeeId, String employeeName, BigDecimal amount) {
}
