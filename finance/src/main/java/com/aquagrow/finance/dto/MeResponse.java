package com.aquagrow.finance.dto;

/**
 * @param branch whether the login belongs to a branch, which has no employees, pay or service companies here
 */
public record MeResponse(String tenantId, boolean branch) {
}
