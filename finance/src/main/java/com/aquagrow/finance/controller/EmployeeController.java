package com.aquagrow.finance.controller;

import com.aquagrow.finance.dto.AdvanceResponse;
import com.aquagrow.finance.dto.ArrangementRequest;
import com.aquagrow.finance.dto.EmployeeRequest;
import com.aquagrow.finance.dto.EmployeeResponse;
import com.aquagrow.finance.dto.PaymentRequest;
import com.aquagrow.finance.dto.ReasonRequest;
import com.aquagrow.finance.dto.WriteOffRequest;
import com.aquagrow.finance.idempotency.IdempotencyService;
import com.aquagrow.finance.idempotency.IdempotentRequest;
import com.aquagrow.finance.security.CallerContext;
import com.aquagrow.finance.service.AdvanceService;
import com.aquagrow.finance.service.EmployeeService;
import com.aquagrow.finance.service.PayReportService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.function.Supplier;

/** The farm's workers and their advances. A change answers with the worker as they are now. */
@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class EmployeeController {

    private final EmployeeService employees;
    private final AdvanceService advances;
    private final PayReportService reports;
    private final IdempotencyService idempotency;

    /** Runs before every request to this controller. */
    @ModelAttribute
    void onlyTheMainAccount() {
        CallerContext.requireMainAccount();
    }

    @GetMapping("/employees")
    public List<EmployeeResponse> list() {
        return reports.employees();
    }

    @PostMapping("/employees")
    public EmployeeResponse create(@RequestHeader("Idempotency-Key") String key,
                                   @Valid @RequestBody EmployeeRequest request) {
        return change(key, IdempotentRequest.of("employees.create", request),
                () -> employees.create(request.toNewEmployee(), request.companyId()).getId());
    }

    @PutMapping("/employees/{id}")
    public EmployeeResponse update(@RequestHeader("Idempotency-Key") String key, @PathVariable String id,
                                   @Valid @RequestBody EmployeeRequest request) {
        return change(key, IdempotentRequest.of("employees.update", request, id),
                () -> employees.update(id, request.version(), request.toNewEmployee()).getId());
    }

    @PostMapping("/employees/{id}/arrangement")
    public EmployeeResponse arrange(@RequestHeader("Idempotency-Key") String key, @PathVariable String id,
                                    @Valid @RequestBody ArrangementRequest request) {
        return change(key, IdempotentRequest.of("employees.arrange", request, id),
                () -> employees.arrange(id, request.fromMonth(), request.companyId()).getId());
    }

    @GetMapping("/employees/{id}/advances")
    public List<AdvanceResponse> advances(@PathVariable String id) {
        return reports.advances(id);
    }

    @PostMapping("/employees/{id}/advances")
    public EmployeeResponse giveAdvance(@RequestHeader("Idempotency-Key") String key, @PathVariable String id,
                                        @Valid @RequestBody PaymentRequest request) {
        return change(key, IdempotentRequest.of("advances.give", request, id),
                () -> advances.give(id, request.amount(), request.date(), request.method()).getEmployeeId());
    }

    @PostMapping("/employees/{id}/write-off")
    public EmployeeResponse writeOff(@RequestHeader("Idempotency-Key") String key, @PathVariable String id,
                                     @Valid @RequestBody WriteOffRequest request) {
        return change(key, IdempotentRequest.of("advances.write-off", request, id), () -> {
            advances.writeOff(id, request.amount(), request.reason());
            return id;
        });
    }

    /** Takes back an advance or a write-off that was entered by mistake. */
    @PostMapping("/advances/{id}/reverse")
    public EmployeeResponse reverse(@RequestHeader("Idempotency-Key") String key, @PathVariable String id,
                                    @Valid @RequestBody ReasonRequest request) {
        return change(key, IdempotentRequest.of("advances.reverse", request, id),
                () -> advances.reverse(id, request.reason()).getEmployeeId());
    }

    /** @param action answers with the worker's id */
    private EmployeeResponse change(String key, IdempotentRequest request, Supplier<String> action) {
        return idempotency.execute(key, request, EmployeeResponse.class, () -> reports.employee(action.get()));
    }
}
