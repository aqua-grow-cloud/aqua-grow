package com.aquagrow.finance.exception;

/** The caller may not do this, whatever they send. Answered with 403. */
public class NotAllowedException extends BusinessException {
    public NotAllowedException(String message) {
        super(message);
    }
}
