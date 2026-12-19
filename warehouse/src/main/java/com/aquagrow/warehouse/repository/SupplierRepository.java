package com.aquagrow.warehouse.repository;

import com.aquagrow.warehouse.model.Supplier;
import org.springframework.data.jpa.repository.JpaRepository;

public interface SupplierRepository extends JpaRepository<Supplier, String> {
}
