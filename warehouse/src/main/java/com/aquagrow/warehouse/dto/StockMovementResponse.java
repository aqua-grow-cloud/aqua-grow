package com.aquagrow.warehouse.dto;

import com.aquagrow.warehouse.model.MovementType;
import com.aquagrow.warehouse.model.StockMovement;

import java.math.BigDecimal;
import java.time.Instant;

public record StockMovementResponse(String id, String feedType, BigDecimal deltaKg, BigDecimal balanceKg,
                                    MovementType type, String reference, Instant createdAt) {

    public static StockMovementResponse of(StockMovement movement) {
        return new StockMovementResponse(movement.getId(), movement.getFeedType(), movement.getDeltaKg(),
                movement.getBalanceKg(), movement.getType(), movement.getReference(), movement.getCreatedAt());
    }
}
