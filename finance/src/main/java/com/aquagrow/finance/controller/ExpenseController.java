package com.aquagrow.finance.controller;

import com.aquagrow.finance.dto.ExpenseDetail;
import com.aquagrow.finance.dto.ExpenseFilter;
import com.aquagrow.finance.dto.ExpensePage;
import com.aquagrow.finance.dto.ExpenseRequest;
import com.aquagrow.finance.dto.ExpenseResponse;
import com.aquagrow.finance.dto.ExpenseSummary;
import com.aquagrow.finance.idempotency.IdempotencyService;
import com.aquagrow.finance.idempotency.IdempotentRequest;
import com.aquagrow.finance.model.ExpenseType;
import com.aquagrow.finance.service.ExpenseReportService;
import com.aquagrow.finance.service.ExpenseService;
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
@RequestMapping("/api/expenses")
@RequiredArgsConstructor
public class ExpenseController {

    private final ExpenseService expenseService;
    private final ExpenseReportService reportService;
    private final IdempotencyService idempotency;

    @GetMapping
    public ExpensePage list(@RequestParam(required = false) LocalDate from,
                            @RequestParam(required = false) LocalDate to,
                            @RequestParam(required = false) String batchId,
                            @RequestParam(required = false) ExpenseType type,
                            @RequestParam(required = false) Boolean needsReview,
                            @RequestParam(defaultValue = "0") int page,
                            @RequestParam(defaultValue = "50") int size) {
        return reportService.list(new ExpenseFilter(from, to, batchId, type, needsReview), page, size);
    }

    /** Every expense of the period up to today, without what was corrected or cancelled. */
    @GetMapping("/entries")
    public List<ExpenseResponse> entries(@RequestParam(required = false) LocalDate from,
                                         @RequestParam(required = false) LocalDate to,
                                         @RequestParam(required = false) String batchId) {
        return reportService.entries(from, to, batchId);
    }

    @GetMapping("/summary")
    public ExpenseSummary summary(@RequestParam(required = false) LocalDate from,
                                  @RequestParam(required = false) LocalDate to,
                                  @RequestParam(required = false) String batchId) {
        return reportService.summary(from, to, batchId);
    }

    @GetMapping("/{id}")
    public ExpenseDetail detail(@PathVariable String id) {
        return reportService.detail(id);
    }

    @PostMapping
    public ExpenseResponse enter(@RequestHeader("Idempotency-Key") String idempotencyKey,
                                 @Valid @RequestBody ExpenseRequest request) {
        return idempotency.execute(idempotencyKey, IdempotentRequest.of("expenses.enter", request),
                ExpenseResponse.class, () -> ExpenseResponse.of(expenseService.enter(request.toNewExpense())));
    }
}
