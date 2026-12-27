package com.aquagrow.finance.service;

import com.aquagrow.finance.dto.PaidExpense;
import com.aquagrow.finance.exception.BusinessException;
import com.aquagrow.finance.exception.NotFoundException;
import com.aquagrow.finance.model.Employee;
import com.aquagrow.finance.model.Expense;
import com.aquagrow.finance.model.ExpenseSource;
import com.aquagrow.finance.model.ExpenseType;
import com.aquagrow.finance.model.Payslip;
import com.aquagrow.finance.repository.ExpenseRepository;
import com.aquagrow.finance.repository.PayslipRepository;
import com.aquagrow.finance.security.Caller;
import com.aquagrow.finance.security.CallerContext;
import com.aquagrow.finance.service.ExpenseService.NewExpense;
import com.aquagrow.finance.service.ExpenseService.NewPayment;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Pays the workers who are not paid through a service company, a month at a time. */
@Service
@RequiredArgsConstructor
@Transactional
public class PayRunService {

    static final int MAX_WORKERS = 500;

    private final PayslipRepository payslips;
    private final EmployeeService employees;
    private final WorkCoverageService coverage;
    private final AdvanceService advances;
    private final ExpenseRepository expenses;
    private final ExpenseService expenseService;
    private final Clock clock;

    /** @param recover the part of the pay to keep back for an advance; none is the same as zero, as for the bonus */
    public record PayLine(String employeeId, BigDecimal base, BigDecimal bonus, BigDecimal recover) {
    }

    /**
     * Makes a pay slip and a Salary expense of base plus bonus for each worker, or for none of them if one is wrong.
     *
     * @param paid when and how the pay was handed over, or none while it is still owed. The amount follows from the
     *             lines.
     */
    public List<Payslip> confirm(YearMonth month, List<PayLine> lines, String batchId, String batchName,
                                 NewPayment paid) {
        LocalDate today = LocalDate.now(clock);
        Dates.requireBegun(month, YearMonth.from(today));
        if (lines == null || lines.isEmpty()) {
            throw new BusinessException("Choose at least one worker");
        }
        if (lines.size() > MAX_WORKERS) {
            throw new BusinessException("A pay run can have at most " + MAX_WORKERS + " workers");
        }
        if (lines.stream().anyMatch(line -> line.employeeId() == null)) {
            throw new BusinessException("The worker is needed");
        }
        Map<String, Employee> workers = employees.hold(lines.stream().map(PayLine::employeeId).toList());
        LocalDate date = Dates.costDate(month, today);
        Set<String> seen = new HashSet<>();
        List<Payslip> made = new ArrayList<>();
        for (PayLine line : lines) {
            Employee worker = workers.get(line.employeeId());
            if (!seen.add(line.employeeId())) {
                throw new BusinessException(worker.getName() + " is listed twice");
            }
            made.add(pay(worker, month, line, date, batchId, batchName, paid));
        }
        return made;
    }

    private Payslip pay(Employee worker, YearMonth month, PayLine line, LocalDate date, String batchId,
                        String batchName, NewPayment paid) {
        BigDecimal base = Money.notNegative(line.base());
        BigDecimal bonus = line.bonus() == null ? Money.ZERO : Money.notNegative(line.bonus());
        BigDecimal recover = line.recover() == null ? Money.ZERO : Money.notNegative(line.recover());
        BigDecimal cost = base.add(bonus);
        if (cost.signum() == 0) {
            throw new BusinessException("The pay of " + worker.getName() + " must be more than zero");
        }
        if (recover.compareTo(cost) > 0) {
            throw new BusinessException("The advance kept back from " + worker.getName()
                    + " cannot be more than the pay of ₹" + cost.toPlainString());
        }
        employees.requireDirect(worker, month);
        Caller caller = CallerContext.require();
        Payslip slip = payslips.save(Payslip.builder()
                .tenantId(caller.tenantId())
                .employeeId(worker.getId())
                .month(month)
                .base(base)
                .bonus(bonus)
                .recovered(recover)
                .createdAt(clock.instant())
                .createdBy(caller.userName())
                .build());
        coverage.cover(worker, month, slip.getId());
        if (recover.signum() > 0) {
            advances.recover(worker, recover, slip, date);
        }
        Expense expense = expenseService.post(new NewExpense(date, ExpenseType.SALARY, null, cost,
                "Pay for " + Dates.text(month), worker.getName(), batchId, batchName), ExpenseSource.SALARY,
                slip.getId(), recover);
        BigDecimal handedOver = cost.subtract(recover);
        if (paid != null && handedOver.signum() > 0) {
            expenseService.pay(expense.getId(), new NewPayment(paid.date(), paid.method(), handedOver));
        }
        return slip;
    }

    /**
     * Takes back a slip with its payment and the advance it kept back, so that the month can be paid again. One copied
     * from the farm app only gives its month back: its cost is a copied expense, which is corrected as such.
     */
    public Payslip cancelPayslip(String payslipId, String reason) {
        String why = ExpenseService.requireReason(reason);
        Payslip slip = payslips.findById(payslipId).orElseThrow(NotFoundException::new);
        employees.hold(List.of(slip.getEmployeeId()));
        Expense expense = expenses.latestOf(ExpenseSource.SALARY, List.of(payslipId)).stream()
                .map(PaidExpense::expense).findFirst().orElse(null);
        if (!coverage.release(payslipId)) {
            throw new BusinessException("This pay slip was already cancelled");
        }
        if (expense != null) {
            expenseService.withdrawWithPayments(expense.getId(), why);
            advances.restore(payslipId, why);
        }
        return slip;
    }
}
