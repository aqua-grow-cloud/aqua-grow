package com.aquagrow.warehouse.controller;

import com.aquagrow.warehouse.dto.OrderMessageResponse;
import com.aquagrow.warehouse.dto.PurchaseOrderRequest;
import com.aquagrow.warehouse.dto.PurchaseOrderResponse;
import com.aquagrow.warehouse.model.PaymentStatus;
import com.aquagrow.warehouse.security.OperatorScope;
import com.aquagrow.warehouse.service.PurchaseOrderService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/operator/orders")
@RequiredArgsConstructor
public class OperatorOrderController {

    private final PurchaseOrderService orderService;

    @GetMapping
    public List<PurchaseOrderResponse> list() {
        return OperatorScope.call(() -> orderService.findAll().stream().map(PurchaseOrderResponse::of).toList());
    }

    @PostMapping
    public PurchaseOrderResponse create(@Valid @RequestBody PurchaseOrderRequest request) {
        return OperatorScope.call(() -> PurchaseOrderResponse.of(orderService.create(request)));
    }

    @GetMapping("/{id}/message")
    public OrderMessageResponse message(@PathVariable String id,
                                        @RequestParam(required = false) String contactPerson,
                                        @RequestParam(required = false) String location) {
        return OperatorScope.call(() -> orderService.message(id, contactPerson, location));
    }

    @PutMapping("/{id}/confirm")
    public PurchaseOrderResponse confirm(@PathVariable String id) {
        return OperatorScope.call(() -> PurchaseOrderResponse.of(orderService.confirm(id)));
    }

    @PutMapping("/{id}/receive")
    public PurchaseOrderResponse receive(@PathVariable String id) {
        return OperatorScope.call(() -> PurchaseOrderResponse.of(orderService.receive(id)));
    }

    @PutMapping("/{id}/payment")
    public PurchaseOrderResponse updatePayment(@PathVariable String id, @RequestParam PaymentStatus status) {
        return OperatorScope.call(() -> PurchaseOrderResponse.of(orderService.updatePayment(id, status)));
    }

    /** Cancels; the order stays in the history. */
    @DeleteMapping("/{id}")
    public PurchaseOrderResponse cancel(@PathVariable String id) {
        return OperatorScope.call(() -> PurchaseOrderResponse.of(orderService.cancel(id)));
    }
}
