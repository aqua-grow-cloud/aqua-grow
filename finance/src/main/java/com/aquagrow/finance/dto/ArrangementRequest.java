package com.aquagrow.finance.dto;

import jakarta.validation.constraints.NotNull;

import java.time.YearMonth;

/** @param companyId none to pay the worker directly */
public record ArrangementRequest(@NotNull YearMonth fromMonth, String companyId) {
}
