package com.aquagrow.finance.exception;

/** No such record. Says the same as for a record of another tenant, so an id reveals nothing. Answered with 404. */
public class NotFoundException extends BusinessException {
    public NotFoundException() {
        super("Not found");
    }
}
