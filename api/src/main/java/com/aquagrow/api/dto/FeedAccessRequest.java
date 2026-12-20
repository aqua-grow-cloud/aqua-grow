package com.aquagrow.api.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * A batch asks the warehouse for daily feed. The batch's name and its ponds are read from the api's own records,
 * never taken from the browser.
 */
public record FeedAccessRequest(
        @NotBlank @Size(max = 255) String batchId,
        @NotEmpty @Size(max = 50) List<@NotBlank @Size(max = 255) String> feedTypes,
        @NotNull @Positive BigDecimal expectedKgPerDay,
        @NotNull LocalDate validFrom,
        @NotNull LocalDate validTo) {
}
