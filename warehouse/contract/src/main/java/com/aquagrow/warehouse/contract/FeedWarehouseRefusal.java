package com.aquagrow.warehouse.contract;

/** The warehouse's no, with the status its REST API answers. Anything else it throws means: outcome unknown. */
public class FeedWarehouseRefusal extends RuntimeException {

    private final int status;

    public FeedWarehouseRefusal(int status, String message) {
        super(message);
        this.status = status;
    }

    public int getStatus() {
        return status;
    }
}
