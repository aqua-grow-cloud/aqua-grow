package com.aquagrow.finance.dto;

import com.aquagrow.finance.model.ServiceCompany;

public record ServiceCompanyResponse(String id, String name, String phone) {

    public static ServiceCompanyResponse of(ServiceCompany c) {
        return new ServiceCompanyResponse(c.getId(), c.getName(), c.getPhone());
    }
}
