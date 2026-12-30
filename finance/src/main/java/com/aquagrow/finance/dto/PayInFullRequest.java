package com.aquagrow.finance.dto;

import com.aquagrow.finance.model.PaymentMethod;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * @param date          of every payment, or null for each harvest's own
 * @param expectedTotal what the person confirmed that the harvests are owed together
 */
public record PayInFullRequest(@NotNull List<@NotNull String> harvestIds, @NotNull PaymentMethod method,
                               LocalDate date, @NotNull BigDecimal expectedTotal) {
}
