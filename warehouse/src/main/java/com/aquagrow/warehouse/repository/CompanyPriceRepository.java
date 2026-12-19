package com.aquagrow.warehouse.repository;

import com.aquagrow.warehouse.model.CompanyPrice;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface CompanyPriceRepository extends JpaRepository<CompanyPrice, String> {

    Optional<CompanyPrice> findByCompanyIdAndStockItemId(String companyId, String stockItemId);

    List<CompanyPrice> findByStockItemIdOrderByCompanyId(String stockItemId);
}
