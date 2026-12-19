package com.aquagrow.warehouse.controller;

import com.aquagrow.warehouse.dto.AccessApproval;
import com.aquagrow.warehouse.dto.AccessResponse;
import com.aquagrow.warehouse.model.AccessStatus;
import com.aquagrow.warehouse.model.Company;
import com.aquagrow.warehouse.security.OperatorScope;
import com.aquagrow.warehouse.service.AccessService;
import com.aquagrow.warehouse.service.CompanyService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/** The operator decides on every company's requests. The decisions can be repeated, so they take no key. */
@RestController
@RequestMapping("/api/operator/access-requests")
@RequiredArgsConstructor
public class OperatorAccessController {

    private final AccessService accessService;

    private final CompanyService companyService;

    @GetMapping
    public List<AccessResponse> list(@RequestParam(required = false) AccessStatus status) {
        return OperatorScope.call(() -> {
            Map<String, String> names = companyService.findAll().stream()
                    .collect(Collectors.toMap(Company::getTenantId, Company::getName));
            return accessService.findAll(status).stream()
                    .map(access -> AccessResponse.of(access, accessService.today(), names.get(access.getTenantId())))
                    .toList();
        });
    }

    @PostMapping("/{id}/approve")
    public AccessResponse approve(@PathVariable String id, @Valid @RequestBody AccessApproval approval) {
        return OperatorScope.call(() -> AccessResponse.of(accessService.approve(id, approval), accessService.today()));
    }

    @PostMapping("/{id}/reject")
    public AccessResponse reject(@PathVariable String id) {
        return OperatorScope.call(() -> AccessResponse.of(accessService.reject(id), accessService.today()));
    }

    @PostMapping("/{id}/revoke")
    public AccessResponse revoke(@PathVariable String id) {
        return OperatorScope.call(() -> AccessResponse.of(accessService.revoke(id), accessService.today()));
    }
}
