package com.aquagrow.finance.model;

/** Where an expense came from. One made by a lease, pay run or bill is corrected there. */
public enum ExpenseSource {
    ENTERED, LEASE, SALARY, SERVICE_BILL, ADVANCE, IMPORT
}
