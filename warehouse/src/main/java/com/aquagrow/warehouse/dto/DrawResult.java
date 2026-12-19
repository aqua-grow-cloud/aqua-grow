package com.aquagrow.warehouse.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/** The issues of a draw, in the order of the request's lines. */
public record DrawResult(List<Issued> issues) {

    public record Issued(String issueId, LocalDate feedingDate, BigDecimal kg, BigDecimal pricePerKg) {
    }
}
