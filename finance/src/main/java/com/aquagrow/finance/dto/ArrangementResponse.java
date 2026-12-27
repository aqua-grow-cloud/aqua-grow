package com.aquagrow.finance.dto;

import java.time.YearMonth;

/** @param companyId none for a worker paid directly */
public record ArrangementResponse(YearMonth fromMonth, String companyId, String companyName) {
}
