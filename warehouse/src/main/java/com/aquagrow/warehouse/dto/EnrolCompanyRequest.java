package com.aquagrow.warehouse.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record EnrolCompanyRequest(
        @NotBlank @Size(max = 255) String companyId,
        @NotBlank @Size(max = 255) String name) {
}
