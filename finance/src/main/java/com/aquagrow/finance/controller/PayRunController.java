package com.aquagrow.finance.controller;

import com.aquagrow.finance.dto.PayMonthLine;
import com.aquagrow.finance.dto.PayRunRequest;
import com.aquagrow.finance.dto.PayRunResult;
import com.aquagrow.finance.dto.PayslipResponse;
import com.aquagrow.finance.dto.ReasonRequest;
import com.aquagrow.finance.idempotency.IdempotencyService;
import com.aquagrow.finance.idempotency.IdempotentRequest;
import com.aquagrow.finance.security.CallerContext;
import com.aquagrow.finance.service.PayReportService;
import com.aquagrow.finance.service.PayRunService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.YearMonth;
import java.util.List;

/** Direct pay. Pay that is still owed is paid as the expense it made, through {@code /api/expenses/{id}/payments}. */
@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class PayRunController {

    private final PayRunService payRuns;
    private final PayReportService reports;
    private final IdempotencyService idempotency;

    /** Runs before every request to this controller. */
    @ModelAttribute
    void onlyTheMainAccount() {
        CallerContext.requireMainAccount();
    }

    /** Everyone who worked in the month, also through a service company, and whether they are paid for it. */
    @GetMapping("/pay-runs")
    public List<PayMonthLine> month(@RequestParam YearMonth month) {
        return reports.month(month);
    }

    @PostMapping("/pay-runs")
    public PayRunResult confirm(@RequestHeader("Idempotency-Key") String key,
                                @Valid @RequestBody PayRunRequest request) {
        return idempotency.execute(key, IdempotentRequest.of("pay-runs.confirm", request), PayRunResult.class,
                () -> new PayRunResult(reports.describe(payRuns.confirm(request.month(), request.lines(),
                        request.batchId(), request.batchName(),
                        request.paid() == null ? null : request.paid().toNewPayment()))));
    }

    @GetMapping("/payslips")
    public List<PayslipResponse> payslips(@RequestParam(required = false) String employeeId,
                                          @RequestParam(required = false) YearMonth month) {
        return reports.payslips(employeeId, month);
    }

    @PostMapping("/payslips/{id}/cancel")
    public PayslipResponse cancel(@RequestHeader("Idempotency-Key") String key, @PathVariable String id,
                                  @Valid @RequestBody ReasonRequest request) {
        return idempotency.execute(key, IdempotentRequest.of("payslips.cancel", request, id), PayslipResponse.class,
                () -> reports.describe(List.of(payRuns.cancelPayslip(id, request.reason()))).getFirst());
    }
}
