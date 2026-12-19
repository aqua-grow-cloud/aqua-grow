package com.aquagrow.warehouse.service;

import com.aquagrow.warehouse.dto.SupplierRequest;
import com.aquagrow.warehouse.exception.BusinessException;
import com.aquagrow.warehouse.model.Supplier;
import com.aquagrow.warehouse.repository.PurchaseOrderRepository;
import com.aquagrow.warehouse.repository.SupplierRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/** The operator's suppliers. Operator records: called inside {@code OperatorScope}. */
@Service
@RequiredArgsConstructor
@Transactional
public class SupplierService {

    private final SupplierRepository suppliers;
    private final PurchaseOrderRepository orders;

    @Value("${warehouse.operator-tenant-id}")
    private String operatorTenantId;

    @Transactional(readOnly = true)
    public List<Supplier> findAll() {
        return suppliers.findAll(Sort.by("name"));
    }

    public Supplier create(SupplierRequest request) {
        Supplier supplier = Supplier.builder().tenantId(operatorTenantId).build();
        apply(request, supplier);
        return suppliers.save(supplier);
    }

    public Supplier update(String id, SupplierRequest request) {
        Supplier supplier = require(id);
        apply(request, supplier);
        supplier.setUpdatedAt(Instant.now());
        return suppliers.saveAndFlush(supplier);
    }

    /** One that has orders stays: their history and messages name it. */
    public void delete(String id) {
        Supplier supplier = require(id);
        if (orders.existsBySupplierId(id)) {
            throw new BusinessException("This supplier has orders and cannot be deleted");
        }
        suppliers.delete(supplier);
    }

    private Supplier require(String id) {
        return suppliers.findById(id).orElseThrow(() -> new BusinessException("There is no such supplier"));
    }

    private static void apply(SupplierRequest request, Supplier supplier) {
        supplier.setName(request.name().trim());
        supplier.setPhone(request.phone());
        supplier.setWhatsappNumber(request.whatsappNumber());
        supplier.setEmail(request.email());
        supplier.setAddress(request.address());
        supplier.setExternalId(request.externalId());
        supplier.setFeedTypes(request.feedTypes() == null
                ? new ArrayList<>() : new ArrayList<>(request.feedTypes()));
        supplier.setOrderTemplate(request.orderTemplate());
    }
}
