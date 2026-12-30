package com.aquagrow.finance.exception;

/** The farm's harvests cannot be read. Answered with 503, so that income is never shown as none. */
public class FarmUnavailableException extends RuntimeException {
    public FarmUnavailableException() {
        this(null);
    }

    public FarmUnavailableException(Throwable cause) {
        super("Income cannot be read right now. Try again in a minute.", cause);
    }
}
