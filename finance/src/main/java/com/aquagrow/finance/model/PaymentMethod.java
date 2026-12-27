package com.aquagrow.finance.model;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

@Getter
@RequiredArgsConstructor
public enum PaymentMethod {
    CASH("Cash"),
    UPI("PhonePe / UPI"),
    BANK("Bank transfer"),
    OTHER("Other");

    /** As people read it. */
    private final String label;
}
