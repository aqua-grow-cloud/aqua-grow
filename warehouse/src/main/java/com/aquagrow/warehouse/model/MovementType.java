package com.aquagrow.warehouse.model;

/** Why stock changed: received from a supplier, corrected by hand, issued to a company, or returned by one. */
public enum MovementType {
    RECEIPT, ADJUSTMENT, ISSUE, RETURN
}
