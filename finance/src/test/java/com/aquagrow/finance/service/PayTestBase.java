package com.aquagrow.finance.service;

import com.aquagrow.finance.dto.ExpenseResponse;
import com.aquagrow.finance.model.Employee;
import com.aquagrow.finance.model.ExpenseSource;
import com.aquagrow.finance.model.PaymentMethod;
import com.aquagrow.finance.security.Caller;
import com.aquagrow.finance.security.CallerContext;
import com.aquagrow.finance.service.EmployeeService.NewEmployee;
import com.aquagrow.finance.service.ExpenseService.NewPayment;
import com.aquagrow.finance.service.PayRunService.PayLine;
import com.aquagrow.finance.support.PostgresTest;
import com.aquagrow.finance.support.TestClock;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.UUID;

/** Workers and their pay on 27 December 2026. */
@PostgresTest
@Import({ExpenseService.class, ExpenseReportService.class, EmployeeService.class, WorkCoverageService.class,
        AdvanceService.class, PayRunService.class, PayReportService.class, ServiceCompanyService.class,
        ServiceBillService.class, ServiceBillReportService.class,
        TestClock.Config.class})
abstract class PayTestBase {

    static final YearMonth NOV = YearMonth.of(2026, 11);
    static final YearMonth DEC = YearMonth.of(2026, 12);
    static final YearMonth JAN = YearMonth.of(2027, 1);
    static final LocalDate DEC_1 = LocalDate.of(2026, 12, 1);
    static final LocalDate DEC_27 = LocalDate.of(2026, 12, 27);

    @Autowired EmployeeService employees;
    @Autowired AdvanceService advances;
    @Autowired PayRunService pay;
    @Autowired PayReportService payReports;
    @Autowired ServiceCompanyService companies;
    @Autowired ServiceBillService bills;
    @Autowired ServiceBillReportService billReports;
    @Autowired ExpenseService expenses;
    @Autowired ExpenseReportService reports;
    @Autowired TestClock clock;
    @Autowired JdbcTemplate jdbc;

    @BeforeEach
    void start() {
        for (String table : new String[] {"service_bill_lines", "service_bills", "work_coverage", "advances", "payslips",
                "pay_arrangements", "employees", "service_companies", "lease_instalments", "lease_ponds", "leases",
                "payments", "expenses"}) {
            jdbc.update("delete from finance." + table);
        }
        today("2026-12-27");
        CallerContext.set(new Caller("t1", null, "ravi"));
    }

    @AfterEach
    void signOut() {
        CallerContext.clear();
    }

    void today(String date) {
        clock.set(Instant.parse(date + "T06:00:00Z"));
    }

    String worker(String name) {
        return worker(name, null);
    }

    String worker(String name, String companyId) {
        Employee e = employees.create(details(name, null, null), companyId);
        return e.getId();
    }

    static NewEmployee details(String name, LocalDate joined, LocalDate left) {
        return new NewEmployee(name, "Supervisor", money("40000"), joined, left, null);
    }

    static BigDecimal money(String amount) {
        return new BigDecimal(amount);
    }

    static PayLine line(String employeeId, String base, String bonus, String recover) {
        return new PayLine(employeeId, money(base), money(bonus), money(recover));
    }

    static NewPayment byBank(LocalDate date) {
        return new NewPayment(date, PaymentMethod.BANK, null);
    }

    List<ExpenseResponse> made(ExpenseSource source) {
        return reports.entries(null, null, null).stream().filter(e -> e.source() == source).toList();
    }

    BigDecimal spent() {
        return reports.summary(null, null, null).spent();
    }

    /** An advance as the copy from the farm app leaves it. */
    void carriedOver(String employeeId, String amount) {
        jdbc.update("""
                insert into finance.advances (id, tenant_id, employee_id, kind, amount, advance_date, pre_switchover,
                    created_at, version) values (?, 't1', ?, 'GIVEN', ?, date '2026-10-01', true, now(), 0)""",
                UUID.randomUUID().toString(), employeeId, money(amount));
    }
}
