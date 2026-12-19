package com.aquagrow.warehouse.controller;

import com.aquagrow.warehouse.dto.SupplierRequest;
import com.aquagrow.warehouse.dto.SupplierResponse;
import com.aquagrow.warehouse.security.OperatorScope;
import com.aquagrow.warehouse.service.SupplierService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/operator/suppliers")
@RequiredArgsConstructor
public class OperatorSupplierController {

    private final SupplierService supplierService;

    @GetMapping
    public List<SupplierResponse> list() {
        return OperatorScope.call(() -> supplierService.findAll().stream().map(SupplierResponse::of).toList());
    }

    @PostMapping
    public SupplierResponse create(@Valid @RequestBody SupplierRequest request) {
        return OperatorScope.call(() -> SupplierResponse.of(supplierService.create(request)));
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
