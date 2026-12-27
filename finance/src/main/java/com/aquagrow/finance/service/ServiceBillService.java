package com.aquagrow.finance.service;

import com.aquagrow.finance.dto.PaidExpense;
import com.aquagrow.finance.exception.BusinessException;
import com.aquagrow.finance.exception.NotFoundException;
import com.aquagrow.finance.model.Employee;
import com.aquagrow.finance.model.Expense;
import com.aquagrow.finance.model.ExpenseSource;
import com.aquagrow.finance.model.ExpenseType;
import com.aquagrow.finance.model.ServiceBill;
import com.aquagrow.finance.model.ServiceBillLine;
import com.aquagrow.finance.model.ServiceCompany;
import com.aquagrow.finance.repository.ExpenseRepository;
import com.aquagrow.finance.repository.ServiceBillLineRepository;
import com.aquagrow.finance.repository.ServiceBillRepository;
import com.aquagrow.finance.repository.ServiceCompanyRepository;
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
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * The bills of service companies. A bill is one expense, whatever number of workers it covers, and is paid as one. A
 * change to an existing bill holds its row.
 */
@Service
@RequiredArgsConstructor
@Transactional
public class ServiceBillService {

    private final ServiceBillRepository bills;
    private final ServiceBillLineRepository billLines;
    private final ServiceCompanyRepository companies;
    private final EmployeeService employees;
    private final WorkCoverageService coverage;
    private final ExpenseRepository expenses;
    private final ExpenseService expenseService;
    private final Clock clock;

    public record BillLine(String employeeId, BigDecimal amount) {
    }

    /**
     * @param fee  what the company asks for itself, or none
     * @param paid what was paid at once, or none
     */
    public record NewBill(String companyId, YearMonth month, List<BillLine> lines, BigDecimal fee, String batchId,
                          String batchName, NewPayment paid) {
    }

    /** Records a bill and one Service company expense for all of it. */
    public ServiceBill confirm(NewBill b) {
        ServiceCompany company = companies.findById(b.companyId()).orElseThrow(NotFoundException::new);
        LocalDate today = LocalDate.now(clock);
        Dates.requireBegun(b.month(), YearMonth.from(today));
        BigDecimal total = requireTotal(b);
        Map<String, Employee> workers = employees.hold(ids(b).toList());
        Caller caller = CallerContext.require();
        ServiceBill bill = bills.save(ServiceBill.builder()
                .tenantId(caller.tenantId())
                .companyId(company.getId())
                .month(b.month())
                .createdAt(clock.instant())
                .createdBy(caller.userName())
                .build());
        cover(bill, b, workers, company);
        Expense expense = expenseService.post(expense(b, total, Dates.costDate(b.month(), today), company),
                ExpenseSource.SERVICE_BILL, bill.getId(), Money.ZERO);
        saveLines(bill, b, expense);
        if (b.paid() != null) {
            expenseService.pay(expense.getId(), b.paid());
        }
        return bill;
    }

    /**
     * Replaces everything about a bill but its company. Its payments stay with it, and a worker who is taken off can be
     * paid another way.
     *
     * @param shownExpenseId the bill's expense as the person saw it; another by now means that someone else corrected
     *                       it, and this correction would undo theirs
     */
    public ServiceBill correct(String billId, String shownExpenseId, NewBill b, String reason) {
        ServiceBill bill = bills.lock(billId).orElseThrow(NotFoundException::new);
        Expense current = requireLive(bill);
        if (!current.getId().equals(shownExpenseId)) {
            throw new BusinessException("This bill was changed meanwhile. Close this and look at it again.");
        }
        if (!bill.getCompanyId().equals(b.companyId())) {
            throw new BusinessException("The company of a bill cannot change. Cancel it and enter a new one.");
        }
        if (b.paid() != null) {
            throw new BusinessException("Record a payment on the bill, not in its correction");
        }
        ServiceCompany company = companies.findById(b.companyId()).orElseThrow(NotFoundException::new);
        LocalDate today = LocalDate.now(clock);
        Dates.requireBegun(b.month(), YearMonth.from(today));
        BigDecimal total = requireTotal(b);
        Set<String> all = Stream.concat(ids(b), billLines.findByExpenseIdIn(List.of(current.getId())).stream()
                .map(ServiceBillLine::getEmployeeId)).collect(Collectors.toSet());
        Map<String, Employee> workers = employees.hold(all);

        LocalDate date = b.month().equals(bill.getMonth()) ? current.getDate() : Dates.costDate(b.month(), today);
        coverage.release(billId);
        cover(bill, b, workers, company);
        bill.setMonth(b.month());
        Expense corrected = expenseService.replace(current.getId(), expense(b, total, date, company), reason);
        saveLines(bill, b, corrected);
        return bill;
    }

    /** Cancels a bill, so that its workers can be billed again. Its payments must be reversed first. */
    public ServiceBill cancel(String billId, String reason) {
        ServiceBill bill = bills.lock(billId).orElseThrow(NotFoundException::new);
        Expense current = requireLive(bill);
        employees.hold(billLines.findByExpenseIdIn(List.of(current.getId())).stream()
                .map(ServiceBillLine::getEmployeeId).toList());
        expenseService.withdraw(current.getId(), reason);
        coverage.release(billId);
        return bill;
    }

    private Expense requireLive(ServiceBill bill) {
        Expense current = expenses.latestOf(ExpenseSource.SERVICE_BILL, List.of(bill.getId())).stream()
                .map(PaidExpense::expense).findFirst().orElseThrow(NotFoundException::new);
        if (!current.isLive()) {
            throw new BusinessException("This bill was already cancelled");
        }
        return current;
    }

    private void cover(ServiceBill bill, NewBill b, Map<String, Employee> workers, ServiceCompany company) {
        Set<String> seen = new HashSet<>();
        for (BillLine line : b.lines()) {
            Employee worker = workers.get(line.employeeId());
            if (!seen.add(line.employeeId())) {
                throw new BusinessException(worker.getName() + " is listed twice");
            }
            if (!company.getId().equals(employees.arrangementFor(worker.getId(), b.month()).getServiceCompanyId())) {
                throw new BusinessException(worker.getName() + " is not paid through " + company.getName() + " in "
                        + Dates.text(b.month()));
            }
            coverage.cover(worker, b.month(), bill.getId());
        }
    }

    private void saveLines(ServiceBill bill, NewBill b, Expense expense) {
        b.lines().forEach(line -> billLines.save(ServiceBillLine.builder()
                .tenantId(bill.getTenantId())
                .billId(bill.getId())
                .expenseId(expense.getId())
                .employeeId(line.employeeId())
                .amount(Money.exact(line.amount()))
                .build()));
    }

    private static NewExpense expense(NewBill b, BigDecimal total, LocalDate date, ServiceCompany company) {
        return new NewExpense(date, ExpenseType.SERVICE_COMPANY, null, total,
                "Bill for " + Dates.text(b.month()), company.getName(), b.batchId(), b.batchName());
    }

    private static Stream<String> ids(NewBill b) {
        return b.lines().stream().map(BillLine::employeeId);
    }

    private static BigDecimal requireTotal(NewBill b) {
        if (b.lines() == null || b.lines().isEmpty()) {
            throw new BusinessException("Choose at least one worker");
        }
        if (b.lines().size() > PayRunService.MAX_WORKERS) {
            throw new BusinessException("A bill can have at most " + PayRunService.MAX_WORKERS + " workers");
        }
        if (b.lines().stream().anyMatch(line -> line.employeeId() == null)) {
            throw new BusinessException("The worker is needed");
        }
        BigDecimal fee = b.fee() == null ? Money.ZERO : Money.notNegative(b.fee());
        return b.lines().stream().map(line -> Money.positive(line.amount())).reduce(fee, BigDecimal::add);
    }
}
