package com.aquagrow.warehouse.service;

import com.aquagrow.warehouse.dto.OrderMessageResponse;
import com.aquagrow.warehouse.dto.PurchaseOrderRequest;
import com.aquagrow.warehouse.exception.BusinessException;
import com.aquagrow.warehouse.model.OrderStatus;
import com.aquagrow.warehouse.model.PaymentStatus;
import com.aquagrow.warehouse.model.PurchaseOrder;
import com.aquagrow.warehouse.model.Supplier;
import com.aquagrow.warehouse.repository.PurchaseOrderRepository;
import com.aquagrow.warehouse.repository.SupplierRepository;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/** The operator's purchase orders. Operator records: called inside {@code OperatorScope}. */
@Service
@RequiredArgsConstructor
@Slf4j
@Transactional
public class PurchaseOrderService {

    private final PurchaseOrderRepository orders;
    private final SupplierRepository suppliers;
    private final StockService stockService;
    private final OrderMessageService messages;
    private final EntityManager entityManager;

    @Value("${warehouse.operator-tenant-id}")
    private String operatorTenantId;

    /** Newest first. */
    @Transactional(readOnly = true)
    public List<PurchaseOrder> findAll() {
        return orders.findAll(Sort.by(Sort.Order.desc("orderDate"), Sort.Order.asc("id")));
    }

    public PurchaseOrder create(PurchaseOrderRequest request) {
        requirePositive(request.quantity(), 14, 3, "The quantity");
        requirePositive(request.pricePerKg(), 12, 2, "The price per kg");
        if (request.feedType() == null || request.feedType().isBlank() || request.feedType().trim().length() > 255) {
            throw new BusinessException("A feed type of up to 255 characters is needed");
        }
        Supplier supplier = requireSupplier(request.supplierId());
        return orders.save(PurchaseOrder.builder()
                .tenantId(operatorTenantId)
                .supplierId(supplier.getId())
                .feedType(request.feedType().trim())
                .quantity(request.quantity())
                .pricePerKg(request.pricePerKg())
                .notes(request.notes())
                .build());
    }

    /** Confirming a confirmed order changes nothing. */
    public PurchaseOrder confirm(String id) {
        PurchaseOrder order = require(id);
        boolean changed = orders.markConfirmed(id, Instant.now()) == 1;
        entityManager.refresh(order);
        if (!changed && order.getStatus() != OrderStatus.CONFIRMED) {
            throw refused(order, "confirmed");
        }
        return order;
    }

    /** Adds the order to the stock. Receiving a received order changes nothing. */
    public PurchaseOrder receive(String id) {
        PurchaseOrder order = require(id);
        // Of two requests at once, the second waits here until the first commits, then changes nothing
        boolean changed = orders.markReceived(id, Instant.now()) == 1;
        entityManager.refresh(order);
        if (changed) {
            stockService.receive(order.getFeedType(), order.getQuantity(), order.getId());
            log.info("Received order {}", id);
        } else if (order.getStatus() != OrderStatus.RECEIVED) {
            throw refused(order, "received");
        }
        return order;
    }

    /** Cancelling a cancelled order changes nothing; a received one cannot be cancelled. */
    public PurchaseOrder cancel(String id) {
        PurchaseOrder order = require(id);
        boolean changed = orders.markCancelled(id) == 1;
        entityManager.refresh(order);
        if (!changed && order.getStatus() != OrderStatus.CANCELLED) {
            throw refused(order, "cancelled");
        }
        return order;
    }

    public PurchaseOrder updatePayment(String id, PaymentStatus status) {
        PurchaseOrder order = require(id);
        orders.markPayment(id, status);
        entityManager.refresh(order);
        return order;
    }

    @Transactional(readOnly = true)
    public OrderMessageResponse message(String id, String contactPerson, String location) {
        PurchaseOrder order = require(id);
        Supplier supplier = requireSupplier(order.getSupplierId());
        String message = messages.message(order, supplier, contactPerson, location);
        String number = supplier.getWhatsappNumber() != null && !supplier.getWhatsappNumber().isBlank()
                ? supplier.getWhatsappNumber() : supplier.getPhone();
        if (number == null || number.isBlank()) {
            return new OrderMessageResponse(message, null, null);
        }
        return new OrderMessageResponse(message, messages.whatsappLink(number, message), number);
    }

    private PurchaseOrder require(String id) {
        return orders.findById(id).orElseThrow(() -> new BusinessException("There is no such order"));
    }

    private Supplier requireSupplier(String id) {
        return suppliers.findById(id).orElseThrow(() -> new BusinessException("There is no such supplier"));
    }

    private static BusinessException refused(PurchaseOrder order, String action) {
        return new BusinessException("A " + order.getStatus().name().toLowerCase(java.util.Locale.ROOT)
                + " order cannot be " + action);
    }

    private static void requirePositive(BigDecimal value, int precision, int scale, String what) {
        StockService.requireDecimal(value, precision, scale, what);
        if (value.signum() <= 0) {
            throw new BusinessException(what + " must be more than zero");
        }
    }
}
