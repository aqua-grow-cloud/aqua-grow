package com.aquagrow.warehouse.dto;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/** What the operator grants: no more than was asked. */
public record AccessApproval(
        @NotEmpty List<String> feedTypes,
        @NotNull BigDecimal maxKgPerDay,
        @NotNull LocalDate validFrom,
        @NotNull LocalDate validTo) {
}
