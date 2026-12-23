package com.aquagrow.api.exception;

public class BusinessException extends RuntimeException {
    public BusinessException(String message) {
        super(message);
    }

    public BusinessException(String message, Throwable cause) {
        super(message, cause);
    }

    /** Whether the very same request, under the same Idempotency-Key, may still get through. */
    public boolean isRetryable() {
        return false;
    }
}
