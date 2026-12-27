package com.aquagrow.finance.controller;

import com.aquagrow.finance.dto.BillCorrectionRequest;
import com.aquagrow.finance.dto.ReasonRequest;
import com.aquagrow.finance.dto.ServiceBillRequest;
import com.aquagrow.finance.dto.ServiceBillResponse;
import com.aquagrow.finance.idempotency.IdempotencyService;
import com.aquagrow.finance.idempotency.IdempotentRequest;
import com.aquagrow.finance.model.ServiceBill;
import com.aquagrow.finance.security.CallerContext;
import com.aquagrow.finance.service.ServiceBillReportService;
import com.aquagrow.finance.service.ServiceBillService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.function.Supplier;

/** The bills of service companies. One is paid as the expense it made, through {@code /api/expenses/{id}/payments}. */
@RestController
@RequestMapping("/api/service-bills")
@RequiredArgsConstructor
public class ServiceBillController {

    private final ServiceBillService bills;
    private final ServiceBillReportService reports;
    private final IdempotencyService idempotency;

    /** Runs before every request to this controller. */
    @ModelAttribute
    void onlyTheMainAccount() {
        CallerContext.requireMainAccount();
    }

    @GetMapping
    public List<ServiceBillResponse> list() {
        return reports.list();
    }

    @PostMapping
    public ServiceBillResponse confirm(@RequestHeader("Idempotency-Key") String key,
                                       @Valid @RequestBody ServiceBillRequest request) {
        return change(key, IdempotentRequest.of("service-bills.confirm", request),
                () -> bills.confirm(request.toNewBill()));
    }

    @PostMapping("/{id}/correct")
    public ServiceBillResponse correct(@RequestHeader("Idempotency-Key") String key, @PathVariable String id,
                                       @Valid @RequestBody BillCorrectionRequest request) {
        return change(key, IdempotentRequest.of("service-bills.correct", request, id),
                () -> bills.correct(id, request.expenseId(), request.bill().toNewBill(), request.reason()));
    }

    @PostMapping("/{id}/cancel")
    public ServiceBillResponse cancel(@RequestHeader("Idempotency-Key") String key, @PathVariable String id,
                                      @Valid @RequestBody ReasonRequest request) {
        return change(key, IdempotentRequest.of("service-bills.cancel", request, id),
                () -> bills.cancel(id, request.reason()));
    }

    private ServiceBillResponse change(String key, IdempotentRequest request, Supplier<ServiceBill> action) {
        return idempotency.execute(key, request, ServiceBillResponse.class,
                () -> reports.detail(action.get().getId()));
    }
}
