package com.aquagrow.finance.dto;

/** @param expense what it costs and what is paid; {@code CANCELLED} if the lease ended before it was due */
public record InstalmentResponse(String id, ExpenseResponse expense) {
}
