package com.aquagrow.api.dto;

/** Live available count of one fish type in one pond, for the harvest-checkout flow. */
public record AvailableFishStock(String fishTypeId, String fishTypeName, int availableCount) {
}
