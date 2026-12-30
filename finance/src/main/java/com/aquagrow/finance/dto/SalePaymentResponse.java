package com.aquagrow.finance.dto;

import com.aquagrow.finance.model.PaymentMethod;
import com.aquagrow.finance.model.SalePayment;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

/**
 * @param reversed   whether it was taken back
 * @param reversalOf on a reversal, the payment it takes back
 */
public record SalePaymentResponse(String id, String harvestId, LocalDate date, PaymentMethod method, BigDecimal amount,
                                  boolean reversed, String reversalOf, String reason, Instant createdAt,
                                  String createdBy) {

    public static SalePaymentResponse of(SalePayment p) {
        return new SalePaymentResponse(p.getId(), p.getHarvestId(), p.getDate(), p.getMethod(), p.getAmount(),
                p.getReversedById() != null, p.getReversalOf(), p.getReason(), p.getCreatedAt(), p.getCreatedBy());
    }
}
