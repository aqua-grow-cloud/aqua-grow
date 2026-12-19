package com.aquagrow.warehouse.repository;

import com.aquagrow.warehouse.model.Company;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CompanyRepository extends JpaRepository<Company, String> {
}
