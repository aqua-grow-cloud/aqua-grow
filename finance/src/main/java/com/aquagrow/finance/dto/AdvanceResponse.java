package com.aquagrow.finance.dto;

import com.aquagrow.finance.model.Advance;
import com.aquagrow.finance.model.AdvanceKind;
import com.aquagrow.finance.model.PaymentMethod;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

/**
 * @param amount    less than zero when it lowers what the worker owes
 * @param takenBack whether a reversal took it back
 * @param reversal  whether it is a reversal itself
 */
public record AdvanceResponse(String id, AdvanceKind kind, BigDecimal amount, LocalDate date, PaymentMethod method,
                              boolean preSwitchover, String reason, boolean takenBack, boolean reversal,
                              Instant createdAt, String createdBy) {

    public static AdvanceResponse of(Advance a) {
        return new AdvanceResponse(a.getId(), a.getKind(), a.getAmount(), a.getDate(), a.getMethod(),
                a.isPreSwitchover(), a.getReason(), a.getReversedById() != null, a.getReversalOf() != null,
                a.getCreatedAt(), a.getCreatedBy());
    }
}
