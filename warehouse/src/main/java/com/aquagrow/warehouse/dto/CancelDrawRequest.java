package com.aquagrow.warehouse.dto;

/** The api undoes the draw a company made, or would make, with this Idempotency-Key. */
public record CancelDrawRequest(String companyId, String key) {
}
