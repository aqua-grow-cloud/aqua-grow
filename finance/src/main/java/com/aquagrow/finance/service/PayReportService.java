package com.aquagrow.finance.service;

import com.aquagrow.finance.dto.AdvanceResponse;
import com.aquagrow.finance.dto.ArrangementResponse;
import com.aquagrow.finance.dto.Balance;
import com.aquagrow.finance.dto.EmployeeResponse;
import com.aquagrow.finance.dto.ExpenseResponse;
import com.aquagrow.finance.dto.PayMonthLine;
import com.aquagrow.finance.dto.PayslipResponse;
import com.aquagrow.finance.exception.NotFoundException;
import com.aquagrow.finance.model.Employee;
import com.aquagrow.finance.model.ExpenseSource;
import com.aquagrow.finance.model.PayArrangement;
import com.aquagrow.finance.model.Payslip;
import com.aquagrow.finance.model.ServiceCompany;
import com.aquagrow.finance.model.WorkCoverage;
import com.aquagrow.finance.repository.AdvanceRepository;
import com.aquagrow.finance.repository.EmployeeRepository;
import com.aquagrow.finance.repository.ExpenseRepository;
import com.aquagrow.finance.repository.PayArrangementRepository;
import com.aquagrow.finance.repository.PayslipRepository;
import com.aquagrow.finance.repository.ServiceCompanyRepository;
import com.aquagrow.finance.repository.WorkCoverageRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/** The farm's workers, what they owe, and what they were paid. */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class PayReportService {

    private static final YearMonth LAST_MONTH = YearMonth.of(9999, 12);

    private final EmployeeRepository employees;
    private final PayArrangementRepository arrangements;
    private final ServiceCompanyRepository companies;
    private final AdvanceRepository advances;
    private final WorkCoverageRepository coverage;
    private final PayslipRepository payslips;
    private final ExpenseRepository expenses;
    private final Clock clock;

    /** Every worker by name, also those who left. */
    public List<EmployeeResponse> employees() {
        Map<String, BigDecimal> balances = balances();
        Map<String, String> companyNames = companyNames();
        Map<String, List<PayArrangement>> arranged = arranged();
        return employees.findAllByOrderByNameAscIdAsc().stream()
                .map(e -> new EmployeeResponse(e.getId(), e.getName(), e.getRole(), e.getMonthlySalary(),
                        e.getJoinedOn(), e.getLeftOn(), e.getWhatsappNumber(),
                        balances.getOrDefault(e.getId(), Money.ZERO),
                        arranged.getOrDefault(e.getId(), List.of()).stream()
                                .map(a -> new ArrangementResponse(a.getFromMonth(), a.getServiceCompanyId(),
                                        name(companyNames, a))).toList(),
                        e.getVersion()))
                .toList();
    }

    public EmployeeResponse employee(String id) {
        return employees().stream().filter(e -> e.id().equals(id)).findFirst().orElseThrow(NotFoundException::new);
    }

    /** Everyone who worked in the month, how they are paid for it, and whether they already are. */
    public List<PayMonthLine> month(YearMonth month) {
        Dates.requireMonth(month, YearMonth.now(clock));
        Map<String, BigDecimal> balances = balances();
        Map<String, String> companyNames = companyNames();
        Map<String, List<PayArrangement>> arranged = arranged();
        Set<String> covered = coverage.findByMonth(month).stream().map(WorkCoverage::getEmployeeId)
                .collect(Collectors.toSet());
        return employees.findAllByOrderByNameAscIdAsc().stream()
                .filter(e -> e.getJoinedOn() == null || !e.getJoinedOn().isAfter(month.atEndOfMonth()))
                .filter(e -> e.getLeftOn() == null || !e.getLeftOn().isBefore(month.atDay(1)))
                .map(e -> {
                    PayArrangement current = arranged.getOrDefault(e.getId(), List.of()).stream()
                            .filter(a -> !a.getFromMonth().isAfter(month)).reduce((earlier, later) -> later)
                            .orElse(null);
                    return new PayMonthLine(e.getId(), e.getName(), e.getRole(), e.getMonthlySalary(),
                            balances.getOrDefault(e.getId(), Money.ZERO),
                            current == null ? null : current.getServiceCompanyId(), name(companyNames, current),
                            covered.contains(e.getId()));
                })
                .toList();
    }

    /** What changed the worker's advance, the latest first. */
    public List<AdvanceResponse> advances(String employeeId) {
        employees.findById(employeeId).orElseThrow(NotFoundException::new);
        return advances.findByEmployeeIdOrderByCreatedAtDescIdDesc(employeeId).stream()
                .map(AdvanceResponse::of).toList();
    }

    /** The slips of one worker or everyone, in one month or all, also cancelled ones. */
    public List<PayslipResponse> payslips(String employeeId, YearMonth month) {
        return describe(payslips.find(employeeId, month == null ? Dates.FIRST_MONTH : month,
                month == null ? LAST_MONTH : month));
    }

    public List<PayslipResponse> describe(List<Payslip> slips) {
        LocalDate today = LocalDate.now(clock);
        Map<String, ExpenseResponse> made = expenses
                .latestOf(ExpenseSource.SALARY, slips.stream().map(Payslip::getId).toList()).stream()
                .collect(Collectors.toMap(e -> e.expense().getSourceId(),
                        e -> ExpenseResponse.of(e.expense(), e.paid(), today)));
        Set<String> covering = coverage.findBySourceIdIn(slips.stream().map(Payslip::getId).toList()).stream()
                .map(WorkCoverage::getSourceId).collect(Collectors.toSet());
        Map<String, String> names = employees.findAllById(slips.stream().map(Payslip::getEmployeeId).toList())
                .stream().collect(Collectors.toMap(Employee::getId, Employee::getName));
        return slips.stream()
                .map(p -> new PayslipResponse(p.getId(), p.getEmployeeId(), names.get(p.getEmployeeId()),
                        p.getMonth(), p.getBase(), p.getBonus(), p.getRecovered(), covering.contains(p.getId()), made.get(p.getId())))
                .toList();
    }

    private Map<String, BigDecimal> balances() {
        return advances.balances().stream().collect(Collectors.toMap(Balance::employeeId, Balance::amount));
    }

    private Map<String, String> companyNames() {
        return companies.findAll().stream().collect(Collectors.toMap(ServiceCompany::getId, ServiceCompany::getName));
    }

    private Map<String, List<PayArrangement>> arranged() {
        return arrangements.findAllByOrderByFromMonthAsc().stream()
                .collect(Collectors.groupingBy(PayArrangement::getEmployeeId));
    }

    private static String name(Map<String, String> companyNames, PayArrangement arrangement) {
        return arrangement == null || arrangement.getServiceCompanyId() == null ? null
                : companyNames.get(arrangement.getServiceCompanyId());
    }
}
