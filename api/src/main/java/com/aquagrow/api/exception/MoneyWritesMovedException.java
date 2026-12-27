package com.aquagrow.api.exception;

/** The api no longer keeps expenses and pay: finance does. */
public class MoneyWritesMovedException extends RuntimeException {

    public MoneyWritesMovedException() {
        super("Expenses and pay are now kept in the finance app");
    }
}
