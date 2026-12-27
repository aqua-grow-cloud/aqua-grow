package com.aquagrow.warehouse.model;

/**
 * Where a change to an access stands. Only a pending one can still be decided. It is replaced when the farm asks for
 * another, and cancelled when its access is revoked or closed.
 */
public enum AccessChangeStatus {
    PENDING, APPROVED, DECLINED, REPLACED, CANCELLED
}
