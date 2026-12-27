package com.aquagrow.mcp.client;

import com.aquagrow.mcp.client.FinanceRecords.Bill;
import com.aquagrow.mcp.client.FinanceRecords.Expense;
import com.aquagrow.mcp.client.FinanceRecords.Lease;
import com.aquagrow.mcp.client.FinanceRecords.Payslip;
import com.aquagrow.mcp.client.FinanceRecords.Worker;
import com.aquagrow.mcp.model.Employee;
import com.aquagrow.mcp.model.Expenditure;
import com.aquagrow.mcp.model.SalaryPayment;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.core.ResolvableType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.stream.Stream;

/**
 * Reads expenses and pay from the finance service as the current caller, once an address for it is set. Finance
 * applies the tenant itself. When it does not answer, every read fails: a figure without expenses would be wrong.
 *
 * Employees, pay slips and bills are for main accounts only; finance refuses them to a branch, and the services check
 * before they ask.
 */
@Component
public class FinanceDataClient {

    static final String UNAVAILABLE = "Expenses are unavailable right now, so no figure can be given. Try again later.";
    static final String DENIED = "Expenses are unavailable to this login. Only managers and admins of the farm can see them.";

    private final ApiHttp http;
    private final boolean on;
    private final Clock clock;

    public FinanceDataClient(@Qualifier("financeRestClient") RestClient restClient,
                             @Value("${aquagrow.mcp.finance.base-url:}") String baseUrl, Clock clock) {
        this.http = new ApiHttp(restClient);
        this.on = !baseUrl.isBlank();
        this.clock = clock;
    }

    /** Whether finance keeps the money records. If not, they are in aqua-grow-api. */
    public boolean isOn() {
        return on;
    }

    /** Every expense up to today, without what was corrected or cancelled. */
    public List<Expense> expenses() {
        return list(Expense.class, "/api/expenses/entries");
    }

    public List<Lease> leases() {
        return list(Lease.class, "/api/leases");
    }

    // ---- in the shapes the farm api gives, for the tools that read either ----

    public List<Expenditure> expenditures() {
        return expenses().stream().map(FinanceDataClient::toExpenditure).toList();
    }

    public List<Expenditure> expendituresByBatch(String batchId) {
        return list(Expense.class, "/api/expenses/entries?batchId={id}", batchId).stream()
                .map(FinanceDataClient::toExpenditure).toList();
    }

    public List<Employee> employees() {
        LocalDate today = LocalDate.now(clock);
        return workers().stream().map(w -> toEmployee(w, w.worksOn(today))).toList();
    }

    /** Only those who work for the farm in the month. */
    public List<Employee> employeesIn(YearMonth month) {
        return workers().stream().filter(w -> w.worksIn(month)).map(w -> toEmployee(w, true)).toList();
    }

    /** Pay slips, and what service companies bill for each worker. Cancelled ones are left out. */
    public List<SalaryPayment> salaryPayments() {
        Stream<SalaryPayment> slips = list(Payslip.class, "/api/payslips").stream()
                .filter(Payslip::coversMonth)
                .map(FinanceDataClient::toSalaryPayment);
        Stream<SalaryPayment> billed = list(Bill.class, "/api/service-bills").stream()
                .filter(b -> !b.expense().cancelled())
                .flatMap(FinanceDataClient::toSalaryPayments);
        return Stream.concat(slips, billed).toList();
    }

    // ---- helpers ----

    private List<Worker> workers() {
        return list(Worker.class, "/api/employees");
    }

    private <T> List<T> list(Class<T> type, String uriTemplate, Object... vars) {
        ParameterizedTypeReference<List<T>> listType = ParameterizedTypeReference.forType(
                ResolvableType.forClassWithGenerics(List.class, type).getType());
        try {
            return http.get(listType, uriTemplate, vars);
        } catch (ApiDeniedException e) {
            throw new ToolUserException(DENIED, e);
        } catch (ToolUserException e) {
            throw new ToolUserException(UNAVAILABLE, e);
        }
    }

    private static Expenditure toExpenditure(Expense e) {
        return Expenditure.builder().id(e.id()).batchId(e.batchId()).date(e.date()).category(e.typeLabel())
                .subType(e.detail()).amount(e.amount()).description(e.description()).build();
    }

    private static Employee toEmployee(Worker w, boolean active) {
        return Employee.builder().id(w.id()).name(w.name()).role(w.role()).salary(w.monthlySalary())
                .advanceTaken(w.advanceBalance()).status(active ? "Active" : "Inactive").joinedDate(w.joinedOn())
                .whatsappNumber(w.whatsappNumber()).build();
    }

    private static SalaryPayment toSalaryPayment(Payslip p) {
        Expense expense = p.expense();
        return SalaryPayment.builder().id(p.id()).employeeId(p.employeeId()).month(p.month().toString())
                .baseSalary(p.base()).bonus(p.bonus()).advanceDeduction(p.recovered())
                .netAmount(p.base() + p.bonus() - p.recovered())
                .date(expense == null ? null : expense.date()).status(expense == null ? null : expense.status())
                .build();
    }

    private static Stream<SalaryPayment> toSalaryPayments(Bill b) {
        return b.lines().stream().map(line -> SalaryPayment.builder().id(b.id()).employeeId(line.employeeId())
                .month(b.month().toString()).baseSalary(line.amount()).netAmount(line.amount())
                .date(b.expense().date()).status(b.expense().status()).paidThrough(b.companyName()).build());
    }
}
