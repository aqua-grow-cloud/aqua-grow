package com.aquagrow.warehouse.dto;

import java.math.BigDecimal;

/** What a company may draw of a feed type: its reservation and the unreserved stock. Never the total stock. */
public record AvailabilityResponse(String feedType, BigDecimal availableKg) {
}
