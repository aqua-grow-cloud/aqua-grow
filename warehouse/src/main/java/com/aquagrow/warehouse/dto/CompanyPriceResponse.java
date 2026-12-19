package com.aquagrow.warehouse.dto;

import com.aquagrow.warehouse.model.CompanyPrice;

import java.math.BigDecimal;

public record CompanyPriceResponse(String companyId, BigDecimal pricePerKg) {

    public static CompanyPriceResponse of(CompanyPrice price) {
        return new CompanyPriceResponse(price.getCompanyId(), price.getPricePerKg());
    }
}
