package com.aquagrow.warehouse.dto;

import java.math.BigDecimal;

public record ReservationResponse(String companyId, String companyName, String stockItemId, String feedType,
                                  BigDecimal reservedKg) {
}
