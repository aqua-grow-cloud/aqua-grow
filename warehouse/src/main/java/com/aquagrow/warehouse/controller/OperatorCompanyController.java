package com.aquagrow.warehouse.controller;

import com.aquagrow.warehouse.dto.CompanyResponse;
import com.aquagrow.warehouse.dto.EnrolCompanyRequest;
import com.aquagrow.warehouse.security.OperatorScope;
import com.aquagrow.warehouse.service.CompanyService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/operator/companies")
@RequiredArgsConstructor
public class OperatorCompanyController {

    private final CompanyService companyService;

    @GetMapping
    public List<CompanyResponse> list() {
        return OperatorScope.call(() -> companyService.findAll().stream().map(CompanyResponse::of).toList());
    }

    @PostMapping
    public CompanyResponse enrol(@Valid @RequestBody EnrolCompanyRequest request) {
        return OperatorScope.call(
                () -> CompanyResponse.of(companyService.enrol(request.companyId(), request.name())));
    }

    @PostMapping("/{companyId}/approve")
    public CompanyResponse approve(@PathVariable String companyId) {
        return OperatorScope.call(() -> CompanyResponse.of(companyService.approve(companyId)));
    }

    @PostMapping("/{companyId}/reject")
    public CompanyResponse reject(@PathVariable String companyId) {
        return OperatorScope.call(() -> CompanyResponse.of(companyService.reject(companyId)));
    }

    @PostMapping("/{companyId}/switch-on")
    public CompanyResponse switchOn(@PathVariable String companyId) {
        return OperatorScope.call(() -> CompanyResponse.of(companyService.switchOn(companyId)));
    }

    @PostMapping("/{companyId}/suspend")
    public CompanyResponse suspend(@PathVariable String companyId) {
        return OperatorScope.call(() -> CompanyResponse.of(companyService.suspend(companyId)));
    }
}
