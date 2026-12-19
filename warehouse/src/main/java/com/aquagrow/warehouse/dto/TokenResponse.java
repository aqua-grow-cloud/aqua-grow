package com.aquagrow.warehouse.dto;

/** A newly collected feed token. Sent once, never stored or logged. */
public record TokenResponse(String token) {

    @Override
    public String toString() {
        return "TokenResponse[token=***]";
    }
}
