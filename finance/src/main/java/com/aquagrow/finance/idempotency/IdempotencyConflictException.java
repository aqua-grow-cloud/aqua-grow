package com.aquagrow.finance.idempotency;

import com.aquagrow.finance.exception.BusinessException;

/** An idempotency key that was already used for a different request. Answered with 422. */
public class IdempotencyConflictException extends BusinessException {
    public IdempotencyConflictException() {
        super("This Idempotency-Key was already used for a different request");
    }
}
