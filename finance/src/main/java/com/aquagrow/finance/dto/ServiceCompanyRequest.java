package com.aquagrow.finance.dto;

import jakarta.validation.constraints.NotBlank;

public record ServiceCompanyRequest(@NotBlank String name, String phone) {
}
