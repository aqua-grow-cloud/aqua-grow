package com.aquagrow.api.exception;

/**
 * The feed warehouse answered a request with a 4xx, carrying its message.
 * <p>
 * Only a {@linkplain #isDecision() decision} says the request itself will never be accepted: 400 (the warehouse's
 * business refusal, such as "This batch already has an open request for feed", or invalid input) and 422 (the
 * Idempotency-Key was used for another request). Anything else (401, 403, 404, 408, 409, 429) is about the caller,
 * the moment or the route, so the same request may still succeed and must be kept.
 */
public class WarehouseRefusalException extends BusinessException {

    private final int status;

    public WarehouseRefusalException(int status, String message) {
        super(message);
        this.status = status;
    }

    public int getStatus() {
        return status;
    }

    public boolean isDecision() {
        return status == 400 || status == 422;
    }

    @Override
    public boolean isRetryable() {
        return !isDecision();
    }
}
