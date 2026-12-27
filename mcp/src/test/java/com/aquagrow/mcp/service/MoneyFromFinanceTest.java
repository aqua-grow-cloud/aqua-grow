package com.aquagrow.mcp.service;

import com.aquagrow.mcp.client.FarmDataClient;
import com.aquagrow.mcp.client.FinanceDataClient;
import com.aquagrow.mcp.client.ToolUserException;
import com.aquagrow.mcp.finance.FinanceReports.BatchFinancials;
import com.aquagrow.mcp.finance.FinanceReports.CategoryAmount;
import com.aquagrow.mcp.finance.FinanceReports.FarmPnl;
import com.aquagrow.mcp.finance.FinanceReports.Payables;
import com.aquagrow.mcp.mcp.FarmConventions;
import com.aquagrow.mcp.model.Batch;
import com.aquagrow.mcp.model.Employee;
import com.aquagrow.mcp.model.Expenditure;
import com.aquagrow.mcp.model.FishSeed;
import com.aquagrow.mcp.model.HarvestLog;
import com.aquagrow.mcp.model.SalaryPayment;
import com.aquagrow.mcp.security.TenantContext;
import com.aquagrow.mcp.service.ResolverService.ResolvedBatch;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.ai.tool.execution.DefaultToolCallResultConverter;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.client.ExpectedCount.manyTimes;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/** The money tools once the finance service keeps the expenses: what they say, on answers in finance's own JSON. */
@ExtendWith(MockitoExtension.class)
class MoneyFromFinanceTest {

    private static final String BASE = "http://finance.test";

    @Mock ResolverService resolver;
    @Mock FarmDataClient farmData;
    @Mock FarmConventions conventions;

    private MockRestServiceServer server;
    private FinanceMcpService money;
    private HRFinanceMcpService people;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder().baseUrl(BASE);
        server = MockRestServiceServer.bindTo(builder).ignoreExpectOrder(true).build();
        Clock clock = Clock.fixed(Instant.parse("2026-12-27T10:00:00Z"), ZoneOffset.UTC);
        FinanceDataClient finance = new FinanceDataClient(builder.build(), BASE, clock);
        money = new FinanceMcpService(resolver, farmData, finance, conventions, clock);
        people = new HRFinanceMcpService(farmData, finance, resolver);

        Jwt jwt = Jwt.withTokenValue("the-token").header("alg", "none").subject("user-1")
                .claim("tenant_id", "t1").issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(60)).build();
        SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(jwt));
        TenantContext.setTenantId("t1");

        Batch batch = Batch.builder().id("b-1").name("Sept Katla").tenantId("t1").fishSeeds(List.of(
                FishSeed.builder().status("Harvested").quantity(1000).sizeGrams(50.0).build())).build();
        HarvestLog harvest = HarvestLog.builder().batchId("b-1").date(LocalDate.of(2026, 12, 5)).biomassWeight(500.0)
                .actualWeight(500.0).revenue(100000.0).commission(0.0).build();
        lenient().when(conventions.currency()).thenReturn("INR");
        lenient().when(resolver.resolveAnyBatch("pond 3"))
                .thenReturn(new ResolvedBatch("b-1", "Sept Katla", List.of("Pond 3"), null, "Completed"));
        lenient().when(farmData.batch("b-1")).thenReturn(batch);
        lenient().when(farmData.harvestLogs()).thenReturn(List.of(harvest));
        lenient().when(farmData.harvestLogsByBatch("b-1")).thenReturn(List.of(harvest));
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
        TenantContext.clear();
    }

    private void answer(String path, String json) {
        server.expect(manyTimes(), requestTo(BASE + path)).andExpect(header("Authorization", "Bearer the-token"))
                .andRespond(withSuccess(json, MediaType.APPLICATION_JSON));
    }

    private static String expense(String id, String date, String type, String amount, String settled, String status,
                                  String batchId) {
        return """
                {"id":"%s","date":"%s","type":"%s","detail":"Detail %s","amount":%s,"settled":%s,"due":%s,"status":"%s",
                 "description":"About %s","payee":"Payee %s","batchId":%s,"batchName":null,"source":"ENTERED",
                 "sourceId":null,"needsReview":false,"legacyMacro":null,"legacyCategory":null,"legacySubType":null,
                 "createdAt":"2026-12-01T00:00:00Z","createdBy":"u"}""".formatted(id, date, type, id, amount, settled,
                new java.math.BigDecimal(amount).subtract(new java.math.BigDecimal(settled)), status, id, id,
                batchId == null ? "null" : "\"" + batchId + "\"");
    }

    private static final String FEED = expense("x1", "2026-12-02", "FEED", "40000.50", "10000.50", "PART_PAID", "b-1");
    private static final String PAY = expense("x2", "2026-12-03", "SALARY", "15000.00", "15000.00", "PAID", "b-1");
    private static final String POWER = expense("x3", "2026-12-04", "POWER", "5000.00", "0.00", "UNPAID", null);

    private static String worker(String id, String name, String joined, String left, String advance) {
        return """
                {"id":"%s","name":"%s","role":"Feeder","monthlySalary":15000.00,"joinedOn":%s,"leftOn":%s,
                 "whatsappNumber":null,"advanceBalance":%s,"arrangements":[],"version":0}""".formatted(id, name,
                joined == null ? "null" : "\"" + joined + "\"", left == null ? "null" : "\"" + left + "\"", advance);
    }

    private static String slip(String id, String worker, String month, boolean covers, String expense) {
        return """
                {"id":"%s","employeeId":"%s","employeeName":"N","month":"%s","base":15000.00,"bonus":500.00,
                 "recovered":1000.00,"coversMonth":%s,"expense":%s}""".formatted(id, worker, month, covers, expense);
    }

    private static String bill(String month, String worker, String status) {
        return """
                {"id":"bill-1","companyId":"c1","companyName":"Sai Services","month":"%s",
                 "lines":[{"employeeId":"%s","employeeName":"N","amount":12000.00}],"fee":500.00,"expense":%s}"""
                .formatted(month, worker, expense("x9", "2026-12-31", "SERVICE_COMPANY", "12500.00", "0.00", status, null));
    }

    // ---- profit ----

    @Test
    void farmPnl_countsSalaryExpensesOnce_andNeverAsksForPayslips() {
        answer("/api/expenses/entries", "[" + FEED + "," + PAY + "," + POWER + "]");

        FarmPnl pnl = money.getFarmPnl("2026-12-01", "2026-12-31");

        assertThat(pnl.total().salaries()).isEqualTo(15000.0);
        assertThat(pnl.total().batchCosts()).isEqualTo(40000.5);
        assertThat(pnl.total().farmCosts()).isEqualTo(5000.0);
        assertThat(pnl.total().totalCosts()).isEqualTo(60000.5);
        assertThat(pnl.total().profit()).isEqualTo(39999.5);
        assertThat(pnl.costByCategory()).containsExactly(new CategoryAmount("Feed", 40000.5),
                new CategoryAmount("Salary", 15000.0), new CategoryAmount("Power", 5000.0));
        assertThat(pnl.costByMacroInvestment()).isEmpty();
        assertThat(pnl.notes()).noneMatch(n -> n.contains("not allocated") || n.contains("base salary"));
        verify(farmData, never()).expenditures();
        verify(farmData, never()).salaryPayments();
    }

    @Test
    void farmPnl_ofABranch_countsItsOwnSalaryExpenses_soTheProfitMatchesFinance() {
        TenantContext.setParentTenantId("root");
        answer("/api/expenses/entries", "[" + PAY + "," + POWER + "]");

        FarmPnl pnl = money.getFarmPnl("2026-12-01", "2026-12-31");

        assertThat(pnl.total().totalCosts()).isEqualTo(20000.0);
        assertThat(pnl.notes()).noneMatch(n -> n.contains("EXCLUDES"));
    }

    @Test
    void batchFinancials_includeSalaryTaggedToTheBatch() {
        answer("/api/expenses/entries?batchId=b-1", "[" + FEED + "," + PAY + "]");

        BatchFinancials f = money.getBatchFinancials("pond 3");

        assertThat(f.totalDirectCost()).isEqualTo(55000.5);
        assertThat(f.profit()).isEqualTo(44999.5);
        assertThat(f.notes()).noneMatch(n -> n.contains("Salaries and other farm-wide") || n.contains("excluded"))
                .anyMatch(n -> n.contains("not tagged to this batch"));
        assertThat(people.getTotalExpenditureByBatch("pond 3").total()).isEqualTo(55000.5);
        assertThat(people.getTotalExpenditureByBatch("pond 3").notes()).isEmpty();
    }

    @Test
    void feedEfficiency_readsFeedSpendFromFinance() {
        answer("/api/expenses/entries?batchId=b-1", "[" + FEED + "," + PAY + "]");

        assertThat(money.getFeedEfficiency("pond 3").feedExpenditure()).isEqualTo(40000.5);
    }

    @Test
    void expendituresCarryFinancesWords() {
        answer("/api/expenses/entries", "[" + FEED + "]");

        assertThat(people.listExpenditures()).containsExactly(Expenditure.builder().id("x1").batchId("b-1")
                .date(LocalDate.of(2026, 12, 2)).category("Feed").subType("Detail x1").amount(40000.5)
                .description("About x1").build());
    }

    // ---- what is owed ----

    private void people() {
        answer("/api/employees", "[" + String.join(",", worker("e1", "Ravi", null, null, "2000.00"),
                worker("e2", "Sita", null, null, "0.00"), worker("e3", "Gopi", null, null, "0.00"),
                worker("e4", "Left", null, "2026-11-30", "0.00"), worker("e5", "New", "2027-01-05", null, "0.00"),
                worker("e6", "Cancelled", null, null, "0.00")) + "]");
        answer("/api/payslips", "[" + String.join(",", slip("p1", "e1", "2026-12", true, POWER),
                slip("p2", "e1", "2026-11", true, "null"), slip("p3", "e6", "2026-12", false, POWER)) + "]");
        answer("/api/service-bills", "[" + bill("2026-12", "e2", "UNPAID") + ","
                + bill("2026-12", "e3", "CANCELLED") + "]");
    }

    @Test
    void payables_listUnpaidExpensesAndUpcomingInstalmentsInRupees() {
        answer("/api/expenses/entries", "[" + POWER + "," + PAY + "," + FEED + "]");
        answer("/api/leases", """
                [{"id":"l1","owner":"Rao","ponds":[{"id":"p1","name":"Pond 1"}],"acres":2.5,"ratePerAcre":null,
                  "start":"2026-01-01","end":"2027-12-31","endReason":null,"endedBy":null,"status":"RUNNING",
                  "total":3,"settled":1,"due":2,"createdAt":"2026-01-01T00:00:00Z","createdBy":"u","instalments":[
                   {"id":"i1","expense":%s},{"id":"i2","expense":%s},{"id":"i3","expense":%s}]}]""".formatted(
                expense("x5", "2026-01-01", "LEASE", "100000.00", "100000.00", "PAID", null),
                expense("x6", "2027-01-01", "LEASE", "200000.00", "50000.00", "UPCOMING", null),
                expense("x7", "2027-06-01", "LEASE", "90000.00", "0.00", "CANCELLED", null)));
        people();

        Payables p = money.getOutstandingPayables(null);

        assertThat(p.unpaidExpenses().totalDue()).isEqualTo(35000.0);
        assertThat(p.unpaidExpenses().expenses()).extracting("id", "date", "type", "payee", "amount", "due")
                .containsExactly(org.assertj.core.groups.Tuple.tuple("x1", "2026-12-02", "Feed", "Payee x1", 40000.5, 30000.0),
                        org.assertj.core.groups.Tuple.tuple("x3", "2026-12-04", "Power", "Payee x3", 5000.0, 5000.0));
        assertThat(p.upcomingLease().totalDue()).isEqualTo(150000.0);
        assertThat(p.upcomingLease().instalments()).singleElement().satisfies(i -> {
            assertThat(i.owner()).isEqualTo("Rao");
            assertThat(i.ponds()).containsExactly("Pond 1");
            assertThat(i.dueDate()).isEqualTo("2027-01-01");
            assertThat(i.due()).isEqualTo(150000.0);
        });
        assertThat(p.salaries().notYetPaid()).extracting("name").containsExactly("Gopi", "Cancelled");
        assertThat(p.salaries().totalAdvanceOutstanding()).isEqualTo(2000.0);
    }

    @Test
    void payables_ofABranch_haveItsExpensesButNoEmployeeData() {
        TenantContext.setParentTenantId("root");
        answer("/api/expenses/entries", "[" + POWER + "]");
        answer("/api/leases", "[]");

        Payables p = money.getOutstandingPayables(null);   // any call for employees, slips or bills would fail here

        assertThat(p.salaries()).isNull();
        assertThat(p.unpaidExpenses().totalDue()).isEqualTo(5000.0);
        assertThatThrownBy(people::listEmployees).hasMessageContaining("main farm account");
        assertThatThrownBy(people::listSalaryPayments).hasMessageContaining("main farm account");
    }

    // ---- people ----

    @Test
    void employeesAndTheirPay_comeFromFinance_companyBillsIncluded() {
        people();

        assertThat(people.listEmployees()).hasSize(6).first().isEqualTo(Employee.builder().id("e1").name("Ravi")
                .role("Feeder").salary(15000.0).advanceTaken(2000.0).status("Active").build());
        assertThat(people.listActiveEmployees()).extracting(Employee::getName).doesNotContain("Left", "New");
        assertThat(people.listSalaryPayments()).containsExactly(
                SalaryPayment.builder().id("p1").employeeId("e1").date(LocalDate.of(2026, 12, 4)).baseSalary(15000.0)
                        .bonus(500.0).advanceDeduction(1000.0).netAmount(14500.0).month("2026-12").status("UNPAID").build(),
                SalaryPayment.builder().id("p2").employeeId("e1").baseSalary(15000.0)
                        .bonus(500.0).advanceDeduction(1000.0).netAmount(14500.0).month("2026-11").build(),
                SalaryPayment.builder().id("bill-1").employeeId("e2").date(LocalDate.of(2026, 12, 31)).baseSalary(12000.0)
                        .netAmount(12000.0).month("2026-12").status("UNPAID").paidThrough("Sai Services").build());
        assertThat(people.listSalaryPaymentsByEmployee("e2")).extracting(SalaryPayment::getId).containsExactly("bill-1");
    }

    @Test
    void aCopiedPaymentThatDoesNotCoverItsMonth_isListedAsUncertain_andDoesNotCountAsPaid() {
        answer("/api/employees", "[" + worker("e1", "Ravi", null, null, "0.00") + "]");
        answer("/api/payslips", "[" + slip("p1", "e1", "2026-11", false, "null") + "]");
        answer("/api/service-bills", "[]");
        answer("/api/expenses/entries", "[]");
        answer("/api/leases", "[]");

        assertThat(people.listSalaryPayments()).singleElement()
                .extracting(SalaryPayment::getId, SalaryPayment::getStatus).containsExactly("p1", "CANCELLED_OR_EXTRA");
        assertThat(money.getOutstandingPayables("2026-11").salaries().notYetPaid()).extracting("name").containsExactly("Ravi");
    }

    @Test
    void advancesOwed_doNotDependOnTheMonthAskedAbout() {
        answer("/api/employees", "[" + worker("e1", "Late", "2026-12-02", null, "10000.00") + "]");
        answer("/api/payslips", "[]");
        answer("/api/service-bills", "[]");
        answer("/api/expenses/entries", "[]");
        answer("/api/leases", "[]");

        Payables p = money.getOutstandingPayables("2026-11");

        assertThat(p.salaries().notYetPaid()).isEmpty();
        assertThat(p.salaries().totalAdvanceOutstanding()).isEqualTo(10000.0);
    }

    @Test
    void unpaidCredits_lowerTheTotalDue_asInFinance() {
        TenantContext.setParentTenantId("root");
        answer("/api/expenses/entries", "[" + POWER + ","
                + expense("x8", "2026-12-06", "FEED", "-1000.00", "0.00", "UNPAID", null) + "]");
        answer("/api/leases", "[]");

        assertThat(money.getOutstandingPayables(null).unpaidExpenses().totalDue()).isEqualTo(4000.0);
    }

    // ---- finance down ----

    @Test
    void financeDown_failsEveryMoneyTool_insteadOfGivingAProfit() {
        server.expect(manyTimes(), request -> { }).andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));

        for (Supplier<?> tool : List.<Supplier<?>>of(() -> money.getFarmPnl("2026-12-01", "2026-12-31"),
                () -> money.getBatchFinancials("pond 3"), () -> money.getOutstandingPayables(null),
                () -> money.getFeedEfficiency("pond 3"), people::listExpenditures, people::listEmployees,
                () -> people.getTotalExpenditureByBatch("pond 3"))) {
            assertThatThrownBy(tool::get).isInstanceOf(ToolUserException.class)
                    .hasMessageContaining("Expenses are unavailable");
        }
        verify(farmData, never()).expenditures();
        verify(farmData, never()).expendituresByBatch(anyString());
    }

    @Test
    void someoneFinanceRefuses_isToldWhoMaySeeExpenses() {
        server.expect(manyTimes(), request -> { }).andRespond(withStatus(HttpStatus.FORBIDDEN));

        assertThatThrownBy(people::listExpenditures).isInstanceOf(ToolUserException.class)
                .hasMessageContaining("Expenses are unavailable").hasMessageContaining("managers");
    }

    // ---- finance off ----

    @Test
    void withoutAnAddress_theToolsUseTheFarmApi_andTheirAnswersLookAsBefore() {
        Clock clock = Clock.fixed(Instant.parse("2026-12-27T10:00:00Z"), ZoneOffset.UTC);
        FinanceDataClient off = new FinanceDataClient(RestClient.create(), " ", clock);
        lenient().when(farmData.salaryPayments()).thenReturn(List.of(SalaryPayment.builder().id("s1").build()));

        Payables p = new FinanceMcpService(resolver, farmData, off, conventions, clock).getOutstandingPayables(null);
        List<SalaryPayment> pay = new HRFinanceMcpService(farmData, off, resolver).listSalaryPayments();

        verify(farmData).employees();
        assertThat(new DefaultToolCallResultConverter().convert(p, Payables.class))
                .contains("feedOrders").doesNotContain("unpaidExpenses").doesNotContain("upcomingLease");
        assertThat(new DefaultToolCallResultConverter().convert(pay, List.class))
                .contains("s1").doesNotContain("paidThrough").doesNotContain("status");
    }
}
