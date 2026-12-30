package com.aquagrow.finance.controller;

import com.aquagrow.finance.contract.HarvestSale;
import com.aquagrow.finance.dto.PaidInFull;
import com.aquagrow.finance.dto.PayInFullRequest;
import com.aquagrow.finance.dto.PaymentRequest;
import com.aquagrow.finance.dto.SaleDetail;
import com.aquagrow.finance.dto.SaleFilter;
import com.aquagrow.finance.dto.SalePage;
import com.aquagrow.finance.dto.SaleResponse;
import com.aquagrow.finance.dto.SaleSummary;
import com.aquagrow.finance.dto.SaleTodo;
import com.aquagrow.finance.idempotency.IdempotencyService;
import com.aquagrow.finance.idempotency.IdempotentRequest;
import com.aquagrow.finance.model.SaleStatus;
import com.aquagrow.finance.service.FarmSales;
import com.aquagrow.finance.service.SalePaymentService;
import com.aquagrow.finance.service.SaleReportService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;

@RestController
@RequestMapping("/api/sales")
@RequiredArgsConstructor
public class SaleController {

    private final SaleReportService reportService;
    private final SalePaymentService paymentService;
    private final FarmSales farmSales;
    private final IdempotencyService idempotency;

    @GetMapping
    public SalePage list(@RequestParam(required = false) LocalDate from,
                         @RequestParam(required = false) LocalDate to,
                         @RequestParam(required = false) String batchId,
                         @RequestParam(required = false) String buyer,
                         @RequestParam(required = false) SaleStatus status,
                         @RequestParam(defaultValue = "false") boolean open,
                         @RequestParam(defaultValue = "0") int page,
                         @RequestParam(defaultValue = "50") int size) {
        return reportService.list(new SaleFilter(from, to, batchId, buyer, status, open), page, size);
    }

    /** Every sale of the period; without one, those without a date too. */
    @GetMapping("/entries")
    public List<SaleResponse> entries(@RequestParam(required = false) LocalDate from,
                                      @RequestParam(required = false) LocalDate to) {
        return reportService.entries(from, to);
    }

    @GetMapping("/summary")
    public SaleSummary summary(@RequestParam(required = false) LocalDate from,
                               @RequestParam(required = false) LocalDate to) {
        return reportService.summary(from, to);
    }

    @GetMapping("/to-do")
    public SaleTodo todo() {
        return reportService.todo();
    }

    @GetMapping("/{id}")
    public SaleDetail detail(@PathVariable String id) {
        return reportService.detail(farmSales.require(id));
    }

    @PostMapping("/{id}/payments")
    public SaleDetail pay(@RequestHeader("Idempotency-Key") String idempotencyKey, @PathVariable String id,
                          @Valid @RequestBody PaymentRequest request) {
        // The farm first, outside the transaction that the key opens
        HarvestSale sale = farmSales.require(id);
        return idempotency.execute(idempotencyKey, IdempotentRequest.of("sales.pay", request, id), SaleDetail.class,
                () -> {
                    paymentService.pay(sale, request.toNewPayment());
                    return reportService.detail(sale);
                });
    }

    /** Pays all that is owed for each harvest: for all of them, or none. */
    @PostMapping("/payments")
    public PaidInFull payInFull(@RequestHeader("Idempotency-Key") String idempotencyKey,
                                @Valid @RequestBody PayInFullRequest request) {
        List<HarvestSale> sales = farmSales.require(request.harvestIds());
        return idempotency.execute(idempotencyKey, IdempotentRequest.of("sales.payInFull", request), PaidInFull.class,
                () -> new PaidInFull(paymentService
                        .payInFull(sales, request.method(), request.date(), request.expectedTotal())
                        .size()));
    }
}
