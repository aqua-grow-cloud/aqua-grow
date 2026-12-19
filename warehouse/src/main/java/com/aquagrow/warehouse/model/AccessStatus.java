package com.aquagrow.warehouse.model;

/**
 * Where a batch's access to feed stands. Rejected, revoked and closed are final. "Expired" is not stored: it is an
 * approved access whose {@code validTo} has passed, and it is final too.
 */
public enum AccessStatus {
    PENDING, APPROVED, REJECTED, REVOKED, CLOSED
}
