package com.aquagrow.warehouse.dto;

import com.aquagrow.warehouse.model.Company;
import com.aquagrow.warehouse.model.CompanyStatus;

public record CompanyResponse(String companyId, String name, CompanyStatus status) {

    public static CompanyResponse of(Company company) {
        return new CompanyResponse(company.getTenantId(), company.getName(), company.getStatus());
    }
}
