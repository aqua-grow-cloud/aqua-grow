package com.aquagrow.warehouse.repository;

import com.aquagrow.warehouse.model.StockItem;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface StockItemRepository extends JpaRepository<StockItem, String> {

    Optional<StockItem> findByFeedKey(String feedKey);
}
