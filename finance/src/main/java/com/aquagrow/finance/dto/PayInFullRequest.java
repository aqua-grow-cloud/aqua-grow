package com.aquagrow.finance.dto;

import com.aquagrow.finance.model.PaymentMethod;
import jakarta.validation.constraints.NotNull;

import java.time.LocalDate;
import java.util.List;

/** @param date of every payment, or null for each harvest's own */
public record PayInFullRequest(@NotNull List<@NotNull String> harvestIds, @NotNull PaymentMethod method,
                               LocalDate date) {
}
