package com.aquagrow.warehouse.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/** A batch asks for daily feed. */
public record AccessRequest(
        @NotBlank @Size(max = 255) String batchId,
        @NotBlank @Size(max = 255) String batchName,
        @Size(max = 100) List<@NotBlank @Size(max = 255) String> pondNames,
        @NotEmpty @Size(max = 50) List<@NotBlank @Size(max = 255) String> feedTypes,
        @NotNull BigDecimal expectedKgPerDay,
        @NotNull LocalDate validFrom,
        @NotNull LocalDate validTo) {
}
