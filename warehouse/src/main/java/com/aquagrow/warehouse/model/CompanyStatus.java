package com.aquagrow.warehouse.model;

public enum CompanyStatus {
    /** May request access, while still feeding from its own stock. */
    ENROLLED,
    /** Switched on: feeds from the warehouse. */
    ACTIVE,
    /** Back on its own stock; its requests are refused. */
    SUSPENDED
}
