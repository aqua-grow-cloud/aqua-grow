package com.aquagrow.warehouse.idempotency;

import com.aquagrow.warehouse.exception.BusinessException;

/** An idempotency key that cannot be used for this request. */
public class IdempotencyConflictException extends BusinessException {

    public enum Reason {
        /** The key was used for a different request. */
        OTHER_REQUEST,
        /** The key was cancelled, so its request may no longer run. */
        CANCELLED
    }

    private final Reason reason;

    public IdempotencyConflictException(Reason reason) {
        super(reason == Reason.OTHER_REQUEST
                ? "This Idempotency-Key was already used for a different request"
                : "This Idempotency-Key was cancelled and cannot be used");
        this.reason = reason;
    }

    public Reason getReason() {
        return reason;
    }
}
