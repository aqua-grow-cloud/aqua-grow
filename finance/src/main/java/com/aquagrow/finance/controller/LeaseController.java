package com.aquagrow.finance.controller;

import com.aquagrow.finance.dto.ConfirmedLease;
import com.aquagrow.finance.dto.EndLeaseRequest;
import com.aquagrow.finance.dto.InstalmentCorrectionRequest;
import com.aquagrow.finance.dto.LeaseRequest;
import com.aquagrow.finance.dto.LeaseResponse;
import com.aquagrow.finance.idempotency.IdempotencyService;
import com.aquagrow.finance.idempotency.IdempotentRequest;
import com.aquagrow.finance.service.LeaseReportService;
import com.aquagrow.finance.service.LeaseService;
import com.aquagrow.finance.service.LeaseService.LeaseResult;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** Leases. An instalment is paid as the expense it made, through {@code /api/expenses/{id}/payments}. */
@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class LeaseController {

    private final LeaseService leaseService;
    private final LeaseReportService reportService;
    private final IdempotencyService idempotency;

    @GetMapping("/leases")
    public List<LeaseResponse> list() {
        return reportService.list();
    }

    @GetMapping("/leases/{id}")
    public LeaseResponse detail(@PathVariable String id) {
        return reportService.detail(id);
    }

    @PostMapping("/leases")
    public ConfirmedLease confirm(@RequestHeader("Idempotency-Key") String idempotencyKey,
                                  @Valid @RequestBody LeaseRequest request) {
        return idempotency.execute(idempotencyKey, IdempotentRequest.of("leases.confirm", request),
                ConfirmedLease.class, () -> {
                    LeaseResult result = leaseService.confirm(request.toNewLease());
                    return new ConfirmedLease(reportService.detail(result.lease().getId()), result.warnings());
                });
    }

    @PostMapping("/leases/{id}/end")
    public LeaseResponse endEarly(@RequestHeader("Idempotency-Key") String idempotencyKey, @PathVariable String id,
                                  @Valid @RequestBody EndLeaseRequest request) {
        return idempotency.execute(idempotencyKey, IdempotentRequest.of("leases.end", request, id),
                LeaseResponse.class, () -> reportService.detail(
                        leaseService.endEarly(id, request.end(), request.reason()).getId()));
    }

    /** Answers with the instalment's lease. */
    @PostMapping("/lease-instalments/{id}/correct")
    public LeaseResponse correctInstalment(@RequestHeader("Idempotency-Key") String idempotencyKey,
                                           @PathVariable String id,
                                           @Valid @RequestBody InstalmentCorrectionRequest request) {
        return idempotency.execute(idempotencyKey, IdempotentRequest.of("leases.correct-instalment", request, id),
                LeaseResponse.class, () -> reportService.detail(leaseService.correctInstalment(id,
                        request.expenseId(), request.instalment().toNewInstalment(), request.reason()).getId()));
    }
}
