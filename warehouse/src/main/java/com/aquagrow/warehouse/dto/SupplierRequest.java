package com.aquagrow.warehouse.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.util.List;

public record SupplierRequest(
        @NotBlank @Size(max = 255) String name,
        @Size(max = 255) String phone,
        @Size(max = 255) String whatsappNumber,
        @Size(max = 255) String email,
        @Size(max = 255) String address,
        @Size(max = 255) String externalId,
        List<@NotBlank @Size(max = 255) String> feedTypes,
        @Size(max = 2000) String orderTemplate) {
}
