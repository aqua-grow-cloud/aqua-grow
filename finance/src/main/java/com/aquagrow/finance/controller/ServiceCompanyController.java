package com.aquagrow.finance.controller;

import com.aquagrow.finance.dto.ServiceCompanyRequest;
import com.aquagrow.finance.dto.ServiceCompanyResponse;
import com.aquagrow.finance.idempotency.IdempotencyService;
import com.aquagrow.finance.idempotency.IdempotentRequest;
import com.aquagrow.finance.security.CallerContext;
import com.aquagrow.finance.service.ServiceCompanyService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** The companies that supply workers to the farm. */
@RestController
@RequestMapping("/api/service-companies")
@RequiredArgsConstructor
public class ServiceCompanyController {

    private final ServiceCompanyService companies;
    private final IdempotencyService idempotency;

    /** Runs before every request to this controller. */
    @ModelAttribute
    void onlyTheMainAccount() {
        CallerContext.requireMainAccount();
    }

    @GetMapping
    public List<ServiceCompanyResponse> list() {
        return companies.list().stream().map(ServiceCompanyResponse::of).toList();
    }

    @PostMapping
    public ServiceCompanyResponse create(@RequestHeader("Idempotency-Key") String key,
                                         @Valid @RequestBody ServiceCompanyRequest request) {
        return idempotency.execute(key, IdempotentRequest.of("service-companies.create", request),
                ServiceCompanyResponse.class,
                () -> ServiceCompanyResponse.of(companies.create(request.name(), request.phone())));
    }

    @PutMapping("/{id}")
    public ServiceCompanyResponse update(@RequestHeader("Idempotency-Key") String key, @PathVariable String id,
                                         @Valid @RequestBody ServiceCompanyRequest request) {
        return idempotency.execute(key, IdempotentRequest.of("service-companies.update", request, id),
                ServiceCompanyResponse.class,
                () -> ServiceCompanyResponse.of(companies.update(id, request.name(), request.phone())));
    }
}
