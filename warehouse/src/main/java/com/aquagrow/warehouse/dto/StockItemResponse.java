package com.aquagrow.warehouse.dto;

import com.aquagrow.warehouse.model.StockItem;

import java.math.BigDecimal;

public record StockItemResponse(String id, String feedType, BigDecimal onHandKg, BigDecimal sellingPrice,
                                BigDecimal threshold) {

    public static StockItemResponse of(StockItem item) {
        return new StockItemResponse(item.getId(), item.getFeedType(), item.getOnHandKg(), item.getSellingPrice(),
                item.getThreshold());
    }
}
