package com.aquagrow.warehouse.controller;

import com.aquagrow.warehouse.dto.SupplierRequest;
import com.aquagrow.warehouse.dto.SupplierResponse;
import com.aquagrow.warehouse.idempotency.IdempotencyService;
import com.aquagrow.warehouse.idempotency.IdempotentRequest;
import com.aquagrow.warehouse.security.OperatorScope;
import com.aquagrow.warehouse.service.SupplierService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/operator/suppliers")
@RequiredArgsConstructor
public class OperatorSupplierController {

    private final SupplierService supplierService;

    private final IdempotencyService idempotency;

    /** Requests of the operator are its own records, so its keys are kept under the operator's tenant. */
    @Value("${warehouse.operator-tenant-id}")
    private String operatorTenantId;

    @GetMapping
    public List<SupplierResponse> list() {
        return OperatorScope.call(() -> supplierService.findAll().stream().map(SupplierResponse::of).toList());
    }

    @PostMapping
    public SupplierResponse create(@RequestHeader("Idempotency-Key") String idempotencyKey,
                                   @Valid @RequestBody SupplierRequest request) {
        return OperatorScope.call(() -> idempotency.execute(operatorTenantId, idempotencyKey,
                IdempotentRequest.of("suppliers.create", request), SupplierResponse.class,
                () -> SupplierResponse.of(supplierService.create(request))));
    }

    @PutMapping("/{id}")
    public SupplierResponse update(@PathVariable String id, @Valid @RequestBody SupplierRequest request) {
        return OperatorScope.call(() -> SupplierResponse.of(supplierService.update(id, request)));
    }

    @DeleteMapping("/{id}")
    public void delete(@PathVariable String id) {
        OperatorScope.call(() -> {
            supplierService.delete(id);
            return null;
        });
    }
}
