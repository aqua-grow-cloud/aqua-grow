package com.aquagrow.finance.controller;

import com.aquagrow.finance.dto.ReasonRequest;
import com.aquagrow.finance.dto.SalePaymentHistory;
import com.aquagrow.finance.idempotency.IdempotencyService;
import com.aquagrow.finance.idempotency.IdempotentRequest;
import com.aquagrow.finance.service.SalePaymentService;
import com.aquagrow.finance.service.SaleReportService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/sale-payments")
@RequiredArgsConstructor
public class SalePaymentController {

    private final SalePaymentService paymentService;
    private final SaleReportService reportService;
    private final IdempotencyService idempotency;

    /**
     * Answers with the payments of the payment's harvest. The farm is not asked, so that a payment whose harvest is
     * gone can be taken back.
     */
    @PostMapping("/{id}/reverse")
    public SalePaymentHistory reverse(@RequestHeader("Idempotency-Key") String idempotencyKey, @PathVariable String id,
                                      @Valid @RequestBody ReasonRequest request) {
        return idempotency.execute(idempotencyKey, IdempotentRequest.of("salePayments.reverse", request, id),
                SalePaymentHistory.class, () -> reportService.history(
                        paymentService.reverse(id, request.reason()).getHarvestId()));
    }
}
