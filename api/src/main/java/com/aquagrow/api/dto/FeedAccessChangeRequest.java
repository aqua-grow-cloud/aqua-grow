package com.aquagrow.api.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/** A farm asks to extend or widen an approved access. It holds every value, changed or not. */
public record FeedAccessChangeRequest(
        @NotEmpty @Size(max = 50) List<@NotBlank @Size(max = 255) String> feedTypes,
        @NotNull @Positive BigDecimal maxKgPerDay,
        @NotNull LocalDate validTo) {
}
