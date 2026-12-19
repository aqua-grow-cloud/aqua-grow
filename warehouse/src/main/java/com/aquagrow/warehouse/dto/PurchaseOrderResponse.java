package com.aquagrow.warehouse.dto;

import com.aquagrow.warehouse.model.OrderStatus;
import com.aquagrow.warehouse.model.PaymentStatus;
import com.aquagrow.warehouse.model.PurchaseOrder;

import java.math.BigDecimal;
import java.time.Instant;

public record PurchaseOrderResponse(String id, String supplierId, String feedType, BigDecimal quantity,
                                    BigDecimal pricePerKg, OrderStatus status, PaymentStatus paymentStatus,
                                    Instant orderDate, Instant confirmationDate, Instant receivedDate,
                                    String notes) {

    public static PurchaseOrderResponse of(PurchaseOrder order) {
        return new PurchaseOrderResponse(order.getId(), order.getSupplierId(), order.getFeedType(),
                order.getQuantity(), order.getPricePerKg(), order.getStatus(), order.getPaymentStatus(),
                order.getOrderDate(), order.getConfirmationDate(), order.getReceivedDate(), order.getNotes());
    }
}
