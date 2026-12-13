package com.aquagrow.api.service;

import com.aquagrow.api.exception.BusinessException;
import com.aquagrow.api.model.FeedOrder;
import com.aquagrow.api.model.OrderStatus;
import com.aquagrow.api.model.PaymentStatus;
import com.aquagrow.api.repository.FeedOrderRepository;
import com.aquagrow.api.repository.FeedStockRepository;
import com.aquagrow.api.security.TenantContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Service
@RequiredArgsConstructor
@Slf4j
public class FeedOrderService {

    private final FeedOrderRepository feedOrderRepository;
    private final FeedStockRepository feedStockRepository;

    @Transactional(readOnly = true)
    public List<FeedOrder> getAllOrders() {
        return feedOrderRepository.findAll();
    }

    @Transactional
    public FeedOrder createOrder(FeedOrder order) {
        String tenantId = TenantContext.getTenantId();
        if (tenantId == null) {
            throw new BusinessException("Tenant context is required");
        }
        order.setTenantId(tenantId);
        order.setStatus(OrderStatus.PENDING);
        order.setPaymentStatus(PaymentStatus.UNPAID);
        order.setOrderDate(LocalDateTime.now());
        return feedOrderRepository.save(order);
    }

    @Transactional
    public Optional<FeedOrder> confirmOrder(String id) {
        return feedOrderRepository.findById(id)
                .map(order -> {
                    String tenantId = order.getTenantId();
                    order.setStatus(OrderStatus.CONFIRMED);
                    order.setConfirmationDate(LocalDateTime.now());
                    log.info("Confirmed order: {} for tenant: {}", id, tenantId);
                    return feedOrderRepository.save(order);
                });
    }

    @Transactional
    public Optional<FeedOrder> receiveOrder(String id) {
        if (id == null)
            return Optional.empty();
        return feedOrderRepository.findById(id)
                .map(order -> {
                    if (order.getStatus() == OrderStatus.RECEIVED
                            || feedOrderRepository.markReceived(id, LocalDateTime.now()) == 0) {
                        // Already received, possibly by a request that ran alongside this one.
                        return feedOrderRepository.findById(id).orElseThrow();
                    }

                    addToStock(order);
                    return feedOrderRepository.findById(id).orElseThrow();
                });
    }

    private void addToStock(FeedOrder order) {
        int updated = feedStockRepository.addStock(
                order.getTenantId(), order.getFeedType(), order.getQuantity(), LocalDateTime.now());
        if (updated == 0) {
            log.warn("Feed stock record not found for type: {}. Cannot auto-update inventory.", order.getFeedType());
            return;
        }
        log.info("Updated stock for {}: +{} kg", order.getFeedType(), order.getQuantity());
    }

    @Transactional
    public Optional<FeedOrder> updatePaymentStatus(String id, PaymentStatus status) {
        if (id == null)
            return Optional.empty();
        return feedOrderRepository.findById(id)
                .map(order -> {
                    order.setPaymentStatus(status);
                    return feedOrderRepository.save(order);
                });
    }

    @Transactional
    public Optional<Void> cancelOrder(String id) {
        if (id == null)
            return Optional.empty();
        return feedOrderRepository.findById(id)
                .map(order -> {
                    order.setStatus(OrderStatus.CANCELLED);
                    feedOrderRepository.save(order);
                    return null;
                });
    }
}
