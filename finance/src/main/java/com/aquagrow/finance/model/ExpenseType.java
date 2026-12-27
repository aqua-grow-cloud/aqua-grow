package com.aquagrow.finance.model;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

@Getter
@RequiredArgsConstructor
public enum ExpenseType {
    FEED("Feed"),
    SEED("Seed"),
    LEASE("Lease"),
    SALARY("Salary"),
    SERVICE_COMPANY("Service company"),
    MEDICINE("Medicine and pond treatment"),
    POWER("Power"),
    WATER("Water"),
    REPAIRS("Repairs and maintenance"),
    EQUIPMENT("Equipment"),
    HARVEST("Harvest"),
    TRANSPORT("Transport"),
    EMPLOYEE_ADVANCE("Employee advance"),
    OTHER("Other");

    /** As people read it. */
    private final String label;
}
