package com.aquagrow.finance.service;

import com.aquagrow.finance.dto.PaidExpense;
import com.aquagrow.finance.exception.BusinessException;
import com.aquagrow.finance.exception.NotFoundException;
import com.aquagrow.finance.model.Advance;
import com.aquagrow.finance.model.AdvanceKind;
import com.aquagrow.finance.model.Employee;
import com.aquagrow.finance.model.Expense;
import com.aquagrow.finance.model.ExpenseSource;
import com.aquagrow.finance.model.ExpenseType;
import com.aquagrow.finance.model.PaymentMethod;
import com.aquagrow.finance.model.Payslip;
import com.aquagrow.finance.repository.AdvanceRepository;
import com.aquagrow.finance.repository.EmployeeRepository;
import com.aquagrow.finance.repository.ExpenseRepository;
import com.aquagrow.finance.security.Caller;
import com.aquagrow.finance.security.CallerContext;
import com.aquagrow.finance.service.ExpenseService.NewExpense;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;

/**
 * Money given to workers ahead of their pay. It is not an expense until it is written off. An advance from before the
 * switchover was one already in the farm app, so there it is the other way round: writing it off changes nothing, and
 * getting it back lowers what the farm spent. Such advances are used up first.
 */
@Service
@RequiredArgsConstructor
@Transactional
public class AdvanceService {

    private final AdvanceRepository advances;
    private final EmployeeRepository employees;
    private final EmployeeService employeeService;
    private final ExpenseRepository expenses;
    private final ExpenseService expenseService;
    private final EntityManager entityManager;
    private final Clock clock;

    public Advance give(String employeeId, BigDecimal amount, LocalDate date, PaymentMethod method) {
        BigDecimal given = Money.positive(amount);
        ExpenseService.requireDate(date);
        expenseService.requireNotAfterToday(date);
        if (method == null) {
            throw new BusinessException("A payment method is needed");
        }
        Employee employee = employees.lock(employeeId).orElseThrow(NotFoundException::new);
        employeeService.requireDirect(employee, YearMonth.from(date));
        return advances.save(entry(employeeId, AdvanceKind.GIVEN, given, date, false).method(method).build());
    }

    /** Gives up getting money back. What was not an expense before becomes one, already settled. */
    public void writeOff(String employeeId, BigDecimal amount, String reason) {
        BigDecimal lost = Money.positive(amount);
        String why = ExpenseService.requireReason(reason);
        Employee employee = employees.lock(employeeId).orElseThrow(NotFoundException::new);
        take(employee, lost, AdvanceKind.WRITTEN_OFF, LocalDate.now(clock), null, why);
    }

    /** Keeps back part of a pay slip, whose worker the caller holds. */
    void recover(Employee employee, BigDecimal amount, Payslip payslip, LocalDate date) {
        take(employee, amount, AdvanceKind.RECOVERED, date, payslip, null);
    }

    /** Owes the worker's advance again after their pay slip is cancelled. */
    void restore(String payslipId, String reason) {
        advances.findByPayslipIdAndReversalOfIsNullAndReversedByIdIsNull(payslipId)
                .forEach(recovery -> takeBack(recovery, reason));
    }

    /** Takes back an advance or a write-off that was entered by mistake. */
    public Advance reverse(String advanceId, String reason) {
        String why = ExpenseService.requireReason(reason);
        Advance advance = advances.findById(advanceId).orElseThrow(NotFoundException::new);
        Employee employee = employees.lock(advance.getEmployeeId()).orElseThrow(NotFoundException::new);
        entityManager.refresh(advance);
        if (advance.getKind() == AdvanceKind.RECOVERED) {
            throw new BusinessException("This was kept back from a pay slip. Cancel the pay slip instead.");
        }
        if (advance.getReversalOf() != null || advance.getReversedById() != null) {
            throw new BusinessException("This entry was already taken back");
        }
        BigDecimal left = advances.balance(employee.getId(), advance.isPreSwitchover());
        if (left.compareTo(advance.getAmount()) < 0) {
            throw new BusinessException("Only ₹" + left.toPlainString()
                    + " of the advance is left. The rest was already recovered or written off.");
        }
        takeBack(advance, why);
        return advance;
    }

    @Transactional(readOnly = true)
    public BigDecimal balance(String employeeId) {
        return advances.balance(employeeId, true).add(advances.balance(employeeId, false));
    }

    private void take(Employee employee, BigDecimal amount, AdvanceKind kind, LocalDate date, Payslip payslip,
                      String reason) {
        BigDecimal old = advances.balance(employee.getId(), true);
        BigDecimal balance = old.add(advances.balance(employee.getId(), false));
        if (amount.compareTo(balance) > 0) {
            throw new BusinessException(employee.getName() + " owes only ₹"
                    + balance.setScale(2).toPlainString() + " of advances");
        }
        BigDecimal fromOld = amount.min(old);
        takeFrom(true, fromOld, employee, kind, date, payslip, reason);
        takeFrom(false, amount.subtract(fromOld), employee, kind, date, payslip, reason);
    }

    private void takeFrom(boolean preSwitchover, BigDecimal amount, Employee employee, AdvanceKind kind,
                          LocalDate date, Payslip payslip, String reason) {
        if (amount.signum() == 0) {
            return;
        }
        Advance entry = advances.save(entry(employee.getId(), kind, amount.negate(), date, preSwitchover)
                .payslipId(payslip == null ? null : payslip.getId())
                .reason(reason)
                .build());
        if (kind == AdvanceKind.RECOVERED && preSwitchover) {
            post(entry, amount.negate(), "Advance from before finance, kept back from the pay for "
                    + Dates.text(payslip.getMonth()), employee);
        } else if (kind == AdvanceKind.WRITTEN_OFF && !preSwitchover) {
            post(entry, amount, "Advance written off: " + reason, employee);
        }
    }

    /** The money changed hands when the advance was given, so the expense is settled from the start. */
    private void post(Advance entry, BigDecimal amount, String description, Employee employee) {
        expenseService.post(new NewExpense(entry.getDate(), ExpenseType.EMPLOYEE_ADVANCE, null, amount, description,
                employee.getName(), null, null), ExpenseSource.ADVANCE, entry.getId(), amount);
    }

    private void takeBack(Advance advance, String reason) {
        Advance reversal = advances.save(entry(advance.getEmployeeId(), advance.getKind(),
                advance.getAmount().negate(), advance.getDate(), advance.isPreSwitchover())
                .method(advance.getMethod())
                .payslipId(advance.getPayslipId())
                .reason(reason)
                .reversalOf(advance.getId())
                .build());
        advance.setReversedById(reversal.getId());
        expenses.latestOf(ExpenseSource.ADVANCE, List.of(advance.getId())).stream()
                .map(PaidExpense::expense).filter(Expense::isLive)
                .forEach(expense -> expenseService.withdraw(expense.getId(), reason));
    }

    private Advance.AdvanceBuilder entry(String employeeId, AdvanceKind kind, BigDecimal amount, LocalDate date,
                                         boolean preSwitchover) {
        Caller caller = CallerContext.require();
        return Advance.builder()
                .tenantId(caller.tenantId())
                .employeeId(employeeId)
                .kind(kind)
                .amount(amount)
                .date(date)
                .preSwitchover(preSwitchover)
                .createdAt(clock.instant())
                .createdBy(caller.userName());
    }
}
