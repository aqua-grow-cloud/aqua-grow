package com.aquagrow.warehouse.controller;

import com.aquagrow.warehouse.dto.MeResponse;
import com.aquagrow.warehouse.service.CompanyService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/me")
@RequiredArgsConstructor
public class MeController {

    private final CompanyService companyService;

    @GetMapping
    public MeResponse me() {
        return new MeResponse(companyService.findCurrent()
                .map(company -> company.getStatus().name())
                .orElse("NOT_ENROLLED"));
    }
}
