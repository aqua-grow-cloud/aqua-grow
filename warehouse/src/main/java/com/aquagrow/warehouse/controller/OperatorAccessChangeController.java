package com.aquagrow.warehouse.controller;

import com.aquagrow.warehouse.dto.AccessChangeApproval;
import com.aquagrow.warehouse.dto.AccessChangeResponse;
import com.aquagrow.warehouse.model.AccessChangeStatus;
import com.aquagrow.warehouse.model.Company;
import com.aquagrow.warehouse.security.OperatorScope;
import com.aquagrow.warehouse.service.AccessChangeService;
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

/**
 * The operator decides on the changes farms ask for. A decision takes no Idempotency-Key: a repeat is refused, as the
 * change is no longer waiting.
 */
@RestController
@RequestMapping("/api/operator/access-changes")
@RequiredArgsConstructor
public class OperatorAccessChangeController {

    private final AccessChangeService changeService;

    private final CompanyService companyService;

    @GetMapping
    public List<AccessChangeResponse> list(@RequestParam(required = false) AccessChangeStatus status) {
        return OperatorScope.call(() -> {
            Map<String, String> names = companyService.findAll().stream()
                    .collect(Collectors.toMap(Company::getTenantId, Company::getName));
            return changeService.toResponses(changeService.findAll(status), names);
        });
    }

    @PostMapping("/{id}/approve")
    public AccessChangeResponse approve(@PathVariable String id, @Valid @RequestBody AccessChangeApproval approval) {
        return OperatorScope.call(() -> changeService.toResponse(changeService.approve(id, approval)));
    }

    @PostMapping("/{id}/decline")
    public AccessChangeResponse decline(@PathVariable String id) {
        return OperatorScope.call(() -> changeService.toResponse(changeService.decline(id)));
    }
}
