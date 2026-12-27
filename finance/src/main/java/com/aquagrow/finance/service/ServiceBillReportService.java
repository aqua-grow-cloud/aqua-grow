package com.aquagrow.finance.service;

import com.aquagrow.finance.dto.BillLineResponse;
import com.aquagrow.finance.dto.ExpenseResponse;
import com.aquagrow.finance.dto.PaidExpense;
import com.aquagrow.finance.dto.ServiceBillResponse;
import com.aquagrow.finance.exception.NotFoundException;
import com.aquagrow.finance.model.Employee;
import com.aquagrow.finance.model.ExpenseSource;
import com.aquagrow.finance.model.ServiceBill;
import com.aquagrow.finance.model.ServiceBillLine;
import com.aquagrow.finance.model.ServiceCompany;
import com.aquagrow.finance.repository.EmployeeRepository;
import com.aquagrow.finance.repository.ExpenseRepository;
import com.aquagrow.finance.repository.ServiceBillLineRepository;
import com.aquagrow.finance.repository.ServiceBillRepository;
import com.aquagrow.finance.repository.ServiceCompanyRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/** The bills of service companies as they stand, with what is paid. */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ServiceBillReportService {

    private final ServiceBillRepository bills;
    private final ServiceBillLineRepository billLines;
    private final ServiceCompanyRepository companies;
    private final EmployeeRepository employees;
    private final ExpenseRepository expenses;
    private final Clock clock;

    /** Every bill, the latest month first, also cancelled ones. */
    public List<ServiceBillResponse> list() {
        return describe(bills.latestFirst());
    }

    public ServiceBillResponse detail(String id) {
        return describe(List.of(bills.findById(id).orElseThrow(NotFoundException::new))).getFirst();
    }

    private List<ServiceBillResponse> describe(List<ServiceBill> found) {
        LocalDate today = LocalDate.now(clock);
        Map<String, ExpenseResponse> made = expenses
                .latestOf(ExpenseSource.SERVICE_BILL, found.stream().map(ServiceBill::getId).toList()).stream()
                .collect(Collectors.toMap(e -> e.expense().getSourceId(), e -> of(e, today)));
        List<ServiceBillLine> lines = billLines.findByExpenseIdIn(
                made.values().stream().map(ExpenseResponse::id).toList());
        Map<String, String> names = employees.findAllById(
                        lines.stream().map(ServiceBillLine::getEmployeeId).collect(Collectors.toSet())).stream()
                .collect(Collectors.toMap(Employee::getId, Employee::getName));
        Map<String, List<BillLineResponse>> linesOf = lines.stream()
                .collect(Collectors.groupingBy(ServiceBillLine::getExpenseId, Collectors.mapping(
                        line -> new BillLineResponse(line.getEmployeeId(), names.get(line.getEmployeeId()),
                                line.getAmount()), Collectors.toList())));
        Map<String, String> companyNames = companies.findAll().stream()
                .collect(Collectors.toMap(ServiceCompany::getId, ServiceCompany::getName));
        return found.stream().map(bill -> {
            ExpenseResponse expense = made.get(bill.getId());
            List<BillLineResponse> own = linesOf.get(expense.id()).stream()
                    .sorted(Comparator.comparing(BillLineResponse::employeeName)
                            .thenComparing(BillLineResponse::employeeId)).toList();
            BigDecimal workers = own.stream().map(BillLineResponse::amount).reduce(Money.ZERO, BigDecimal::add);
            return new ServiceBillResponse(bill.getId(), bill.getCompanyId(), companyNames.get(bill.getCompanyId()),
                    bill.getMonth(), own, expense.amount().subtract(workers), expense);
        }).toList();
    }

    private static ExpenseResponse of(PaidExpense e, LocalDate today) {
        return ExpenseResponse.of(e.expense(), e.paid(), today);
    }
}
