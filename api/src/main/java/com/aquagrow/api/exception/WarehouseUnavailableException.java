package com.aquagrow.api.exception;

/**
 * The feed warehouse could not be reached or did not answer properly. Unlike a refusal, the request may or may not
 * have taken effect there, so whatever was sent can be sent again under the same Idempotency-Key.
 */
public class WarehouseUnavailableException extends BusinessException {

    public static final String MESSAGE = "The feed warehouse cannot be reached. Try again in a few minutes.";

    public WarehouseUnavailableException() {
        super(MESSAGE);
    }

    public WarehouseUnavailableException(Throwable cause) {
        super(MESSAGE, cause);
    }

    @Override
    public boolean isRetryable() {
        return true;
    }
}
