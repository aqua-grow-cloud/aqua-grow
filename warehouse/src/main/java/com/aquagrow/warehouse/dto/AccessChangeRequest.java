package com.aquagrow.warehouse.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/** What a farm wants an approved access to become. It holds every value, changed or not. */
public record AccessChangeRequest(
        @NotEmpty @Size(max = 50) List<@NotBlank @Size(max = 255) String> feedTypes,
        @NotNull BigDecimal maxKgPerDay,
        @NotNull LocalDate validTo) {
}
