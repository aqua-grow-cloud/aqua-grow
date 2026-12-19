package com.aquagrow.warehouse.dto;

import com.aquagrow.warehouse.model.Supplier;

import java.util.List;

public record SupplierResponse(String id, String name, String phone, String whatsappNumber, String email,
                               String address, String externalId, List<String> feedTypes, String orderTemplate) {

    public static SupplierResponse of(Supplier supplier) {
        return new SupplierResponse(supplier.getId(), supplier.getName(), supplier.getPhone(),
                supplier.getWhatsappNumber(), supplier.getEmail(), supplier.getAddress(), supplier.getExternalId(),
                List.copyOf(supplier.getFeedTypes()), supplier.getOrderTemplate());
    }
}
