package com.aquagrow.finance.controller;

import com.aquagrow.finance.dto.ExpenseDetail;
import com.aquagrow.finance.dto.ReasonRequest;
import com.aquagrow.finance.idempotency.IdempotencyService;
import com.aquagrow.finance.idempotency.IdempotentRequest;
import com.aquagrow.finance.service.ExpenseReportService;
import com.aquagrow.finance.service.ExpenseService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/payments")
@RequiredArgsConstructor
public class PaymentController {

    private final ExpenseService expenseService;
    private final ExpenseReportService reportService;
    private final IdempotencyService idempotency;

    /** Answers with the payment's expense. */
    @PostMapping("/{id}/reverse")
    public ExpenseDetail reverse(@RequestHeader("Idempotency-Key") String idempotencyKey, @PathVariable String id,
                                 @Valid @RequestBody ReasonRequest request) {
        return idempotency.execute(idempotencyKey, IdempotentRequest.of("payments.reverse", request, id),
                ExpenseDetail.class, () -> reportService.detail(
                        expenseService.reversePayment(id, request.reason()).getExpenseId()));
    }
}
