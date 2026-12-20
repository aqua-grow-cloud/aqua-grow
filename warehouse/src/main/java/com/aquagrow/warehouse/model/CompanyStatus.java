package com.aquagrow.warehouse.model;

public enum CompanyStatus {
    /** Asked to enrol; not enrolled until the operator approves. */
    REQUESTED,
    /** The operator turned the request down; the company may ask again. */
    REJECTED,
    /** May request access, while still feeding from its own stock. */
    ENROLLED,
    /** Switched on: feeds from the warehouse. */
    ACTIVE,
    /** Back on its own stock; its requests are refused. */
    SUSPENDED;

    /** False for a company that only asked to enrol, whether or not it has been turned down. */
    public boolean isEnrolled() {
        return this != REQUESTED && this != REJECTED;
    }
}
