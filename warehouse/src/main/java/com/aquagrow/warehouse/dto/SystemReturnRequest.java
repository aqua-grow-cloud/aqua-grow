package com.aquagrow.warehouse.dto;

import java.math.BigDecimal;

/** The api returns feed of a company's issue when no user is signed in. */
public record SystemReturnRequest(String companyId, BigDecimal kg) {
}
