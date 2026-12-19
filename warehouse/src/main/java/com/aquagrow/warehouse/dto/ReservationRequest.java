package com.aquagrow.warehouse.dto;

import java.math.BigDecimal;

/** Sets how much of a feed type is held for a company; zero releases it. */
public record ReservationRequest(String companyId, String feedType, BigDecimal kg) {
}
