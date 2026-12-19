package com.aquagrow.warehouse.repository;

import com.aquagrow.warehouse.model.StockMovement;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface StockMovementRepository extends JpaRepository<StockMovement, String> {

    List<StockMovement> findAllBy(Pageable page);

    List<StockMovement> findByStockItemId(String stockItemId, Pageable page);
}
