package com.aquagrow.api.exception;

/**
 * Not done, but not refused either: something is still pending, so the client should keep its Idempotency-Key and
 * send the same request again.
 */
public class RetryableException extends BusinessException {

    public RetryableException(String message) {
        super(message);
    }

    public RetryableException(String message, Throwable cause) {
        super(message, cause);
    }

    @Override
    public boolean isRetryable() {
        return true;
    }
}
