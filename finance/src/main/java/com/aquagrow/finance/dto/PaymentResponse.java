package com.aquagrow.finance.dto;

import com.aquagrow.finance.model.Payment;
import com.aquagrow.finance.model.PaymentMethod;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

/**
 * @param reversed   whether it was taken back
 * @param reversalOf on a reversal, the payment it takes back
 */
public record PaymentResponse(String id, LocalDate date, PaymentMethod method, BigDecimal amount, boolean reversed,
                              String reversalOf, String reason, Instant createdAt, String createdBy) {

    public static PaymentResponse of(Payment p) {
        return new PaymentResponse(p.getId(), p.getDate(), p.getMethod(), p.getAmount(), p.getReversedById() != null,
                p.getReversalOf(), p.getReason(), p.getCreatedAt(), p.getCreatedBy());
    }
}
