package com.aquagrow.finance.service;

import com.aquagrow.finance.exception.BusinessException;
import com.aquagrow.finance.exception.NotFoundException;
import com.aquagrow.finance.model.Employee;
import com.aquagrow.finance.model.PayArrangement;
import com.aquagrow.finance.model.PayKind;
import com.aquagrow.finance.model.ServiceCompany;
import com.aquagrow.finance.repository.EmployeeRepository;
import com.aquagrow.finance.repository.PayArrangementRepository;
import com.aquagrow.finance.repository.ServiceCompanyRepository;
import com.aquagrow.finance.repository.WorkCoverageRepository;
import com.aquagrow.finance.security.Caller;
import com.aquagrow.finance.security.CallerContext;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.TreeSet;

/** The farm's workers, and whether each is paid directly or through a service company. */
@Service
@RequiredArgsConstructor
@Transactional
public class EmployeeService {

    private final EmployeeRepository employees;
    private final PayArrangementRepository arrangements;
    private final ServiceCompanyRepository companies;
    private final WorkCoverageRepository coverage;
    private final Clock clock;

    /** @param leftOn the last day of work, if it is known */
    public record NewEmployee(String name, String role, BigDecimal monthlySalary, LocalDate joinedOn, LocalDate leftOn,
                              String whatsappNumber) {
    }

    /** @param companyId the company the worker is paid through from the start, or none to pay them directly */
    public Employee create(NewEmployee e, String companyId) {
        Caller caller = CallerContext.require();
        Employee employee = Employee.builder()
                .tenantId(caller.tenantId())
                .createdAt(clock.instant())
                .createdBy(caller.userName())
                .build();
        apply(e, employee);
        employees.save(employee);
        if (companyId != null) {
            saveArrangement(employee.getId(), Dates.FIRST_MONTH, companyId);
        }
        return employee;
    }

    /** @param shownVersion the version the person changed; another by now means that someone else changed it */
    public Employee update(String id, Long shownVersion, NewEmployee e) {
        Employee employee = employees.lock(id).orElseThrow(NotFoundException::new);
        if (!employee.getVersion().equals(shownVersion)) {
            throw new BusinessException("These details were changed meanwhile. Close this and look at them again.");
        }
        apply(e, employee);
        return employee;
    }

    private static void apply(NewEmployee e, Employee employee) {
        if (e.joinedOn() != null) {
            ExpenseService.requireDate(e.joinedOn());
        }
        if (e.leftOn() != null) {
            ExpenseService.requireDate(e.leftOn());
            if (e.joinedOn() != null && e.leftOn().isBefore(e.joinedOn())) {
                throw new BusinessException("The last day cannot be before the day of joining");
            }
        }
        employee.setName(ExpenseService.required(e.name(), "name"));
        employee.setRole(ExpenseService.text(e.role(), ExpenseService.MAX_TEXT, "role"));
        employee.setMonthlySalary(Money.notNegative(e.monthlySalary()));
        employee.setJoinedOn(e.joinedOn());
        employee.setLeftOn(e.leftOn());
        employee.setWhatsappNumber(ExpenseService.text(e.whatsappNumber(), ExpenseService.MAX_TEXT, "WhatsApp number"));
    }

    /**
     * Pays a worker directly, or through a company, from a month on. Choosing the same month again replaces the
     * choice; a later one that was already made still holds.
     *
     * @param companyId none to pay the worker directly
     */
    public Employee arrange(String employeeId, YearMonth from, String companyId) {
        Dates.requireMonth(from, YearMonth.now(clock));
        Employee employee = employees.lock(employeeId).orElseThrow(NotFoundException::new);
        coverage.findFirstByEmployeeIdAndMonthGreaterThanEqualOrderByMonthDesc(employeeId, from).ifPresent(paid -> {
            throw new BusinessException(employee.getName() + " is already paid for " + Dates.text(paid.getMonth())
                    + ". Choose a later month.");
        });
        saveArrangement(employeeId, from, companyId);
        return employee;
    }

    private void saveArrangement(String employeeId, YearMonth from, String companyId) {
        if (companyId != null) {
            companies.findById(companyId).orElseThrow(NotFoundException::new);
        }
        Caller caller = CallerContext.require();
        PayArrangement arrangement = arrangements.findByEmployeeIdAndFromMonth(employeeId, from)
                .orElseGet(() -> PayArrangement.builder()
                        .tenantId(caller.tenantId()).employeeId(employeeId).fromMonth(from).build());
        arrangement.setKind(companyId == null ? PayKind.DIRECT : PayKind.SERVICE_COMPANY);
        arrangement.setServiceCompanyId(companyId);
        arrangement.setCreatedAt(clock.instant());
        arrangement.setCreatedBy(caller.userName());
        arrangements.save(arrangement);
    }

    /** How a worker is paid for a month: directly, unless arranged otherwise. */
    @Transactional(readOnly = true)
    public PayArrangement arrangementFor(String employeeId, YearMonth month) {
        return arrangements.findFirstByEmployeeIdAndFromMonthLessThanEqualOrderByFromMonthDesc(employeeId, month)
                .orElseGet(() -> PayArrangement.builder()
                        .employeeId(employeeId).fromMonth(Dates.FIRST_MONTH).kind(PayKind.DIRECT).build());
    }

    void requireDirect(Employee employee, YearMonth month) {
        PayArrangement arrangement = arrangementFor(employee.getId(), month);
        if (arrangement.getKind() != PayKind.DIRECT) {
            throw new BusinessException(employee.getName() + " is paid through "
                    + companies.findById(arrangement.getServiceCompanyId()).map(ServiceCompany::getName).orElse("a company")
                    + " in " + Dates.text(month));
        }
    }

    /** Holds these workers until the transaction ends, always in the same order so that two runs cannot block each other. */
    Map<String, Employee> hold(Collection<String> ids) {
        Map<String, Employee> held = new HashMap<>();
        for (String id : new TreeSet<>(ids)) {
            held.put(id, employees.lock(id).orElseThrow(NotFoundException::new));
        }
        return held;
    }
}
