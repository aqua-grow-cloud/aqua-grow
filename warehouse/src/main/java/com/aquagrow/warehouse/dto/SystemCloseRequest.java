package com.aquagrow.warehouse.dto;

/** The api closes a company's access when the batch ends. */
public record SystemCloseRequest(String companyId) {
}
