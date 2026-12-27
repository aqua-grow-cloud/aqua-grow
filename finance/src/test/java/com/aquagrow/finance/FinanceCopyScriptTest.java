package com.aquagrow.finance;

import com.aquagrow.finance.support.FarmDatabase;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.containers.Container.ExecResult;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** {@code scripts/finance-copy.sql}, run with psql as finance's user. */
class FinanceCopyScriptTest {

    private static final String ZONE = "Asia/Kolkata";
    private static final String DAY = "2026-03-05";

    private static FarmDatabase database;
    private static JdbcTemplate api;
    private static JdbcTemplate finance;

    @BeforeAll
    static void start() throws Exception {
        database = new FarmDatabase();
        api = database.as(FarmDatabase.API);
        finance = database.as(FarmDatabase.FINANCE);
    }

    @AfterAll
    static void stop() {
        database.close();
    }

    @BeforeEach
    void empty() {
        api.execute("truncate public.expenditures, public.employees, public.salary_payments");
        api.execute("delete from public.batches");
        finance.execute("truncate finance.expenses, finance.employees cascade");
    }

    // --- expenses: labels ---

    @Test
    void theFirstRuleThatMatchesTheLabelsGivesTheType() {
        String[][] rules = {
                {"LEASE", "Yeild", "LEASE", "LEASE"},
                {"LEASE", "Salary", "Feed", "LEASE"},
                {"ADVANCE", "Salary", "Srinu", "EMPLOYEE_ADVANCE"},
                {"NO_RETURN", "PhonePay", " Employee_Advance ", "EMPLOYEE_ADVANCE"},
                {"SALARY", "Other", "x", "SALARY"},
                {"INVESTMENT", "Salary", "Feeder", "SALARY"},
                {"NO_RETURN", "Account transfer", "Salary", "SALARY"},
                {"NO_RETURN", "CASH", "Monthly Salary", "SALARY"},
                {"NO_RETURN", "CASH", "weekly salary", "SALARY"},
                {"Harvesting", "Transport", "Bolloro", "HARVEST"},
                {"INVESTMENT", "Harvest", "x", "HARVEST"},
                {"NO_RETURN", "Yeild", "YEILD_CATCH", "HARVEST"},
                {"FEED", "FEED", "FEED_TRANSPORT", "TRANSPORT"},
                {"NO_RETURN", "PhonePay", "SEED_TRANSPORT", "TRANSPORT"},
                {"INVESTMENT", "Transport", "x", "TRANSPORT"},
                {"NO_RETURN", "PhonePay", "SEED_CATLA_SILAVATHI", "SEED"},
                {"INVESTMENT", "Seed", "Phangus", "SEED"},
                {"INVESTMENT", "Other", "Fingerlings", "SEED"},
                {"FEED", "Other", "x", "FEED"},
                {"TAVUDU", "Other", "TAVUDU", "FEED"},
                {"INVESTMENT", "Feed", "Unload", "FEED"},
                {"NO_RETURN", "NoReturn", "Feed", "FEED"},
                {"NO_RETURN", "Account transfer", "FEED_CHAKKA", "FEED"},
                {"NO_RETURN", "Other", "Pellets", "FEED"},
                {"NO_RETURN", "Yeild", "Medicine", "MEDICINE"},
                {"NO_RETURN", "Medicines", "x", "MEDICINE"},
                {"NO_RETURN", "PhonePay", "DISINFECTION", "MEDICINE"},
                {"NO_RETURN", "NoReturn", "Potasium", "MEDICINE"},
                {"MAINTENANCE", "Power", "Monthly-Bill", "POWER"},
                {"INVESTMENT", "Current", "Bill", "POWER"},
                {"INVESTMENT", "Electricity", "x", "POWER"},
                {"NO_RETURN", "PhonePay", "Electricity_BILL", "POWER"},
                {"NO_RETURN", "NoReturn", "ELETRICITY", "POWER"},
                {"NO_RETURN", "NoReturn", "Current Bill", "POWER"},
                {"MAINTENANCE", "Water", "Overflow", "WATER"},
                {"INVESTMENT", "Equipment", "x", "EQUIPMENT"},
                {"INVESTMENT", "Other", "AREATOR", "EQUIPMENT"},
                {"TO_POND", "PhonePay", "AREATORS", "EQUIPMENT"},
                {"TO_POND", "PhonePay", "Boat", "EQUIPMENT"},
                {"MAINTENANCE", "Other", "x", "REPAIRS"},
                {"NO_RETURN", "Maintenance", "x", "REPAIRS"},
                {"TO_POND", "PhonePay", "SHED_REPAIR", "REPAIRS"},
                {"Testing", "Other", "WaterTesting", "OTHER"},
                {"", "", "", "OTHER"},
                {null, null, null, "OTHER"},
        };
        for (int i = 0; i < rules.length; i++) {
            expenditure("e" + i, "t1", DAY, rules[i][0], rules[i][1], rules[i][2], "100");
        }
        copied();
        for (int i = 0; i < rules.length; i++) {
            Map<String, Object> made = expense("e" + i);
            assertThat(made).as(String.join("/", java.util.Arrays.asList(rules[i]))).containsEntry("type", rules[i][3])
                    .containsEntry("needs_review", rules[i][3].equals("OTHER"))
                    .containsEntry("legacy_macro", rules[i][0]).containsEntry("legacy_category", rules[i][1])
                    .containsEntry("legacy_sub_type", rules[i][2]);
        }
    }

    @Test
    void aCategoryThatWasReallyAPaymentMethodBecomesIt() {
        expenditure("e1", "t1", DAY, "FEED", "PhonePay", "x", "1");
        expenditure("e2", "t1", DAY, "FEED", " CASH ", "x", "1");
        expenditure("e3", "t1", DAY, "FEED", "Account transfer", "x", "1");
        expenditure("e4", "t1", DAY, "FEED", "Feed", "x", "1");
        copied();
        assertThat(finance.queryForList("select method from finance.payments order by expense_id", String.class))
                .containsExactly("UPI", "CASH", "BANK", "OTHER");
    }

    // --- expenses: figures ---

    @Test
    void anExpenseKeepsItsIdDateAmountAndWordsAndIsPaidOnItsOwnDate() {
        batch("b1", "t1", "Batch 818a");
        expenditure("e1", "t1", DAY, "FEED", "PhonePay", " Pellets ", "592350.55");
        api.update("update public.expenditures set batch_id = 'b1', description = 'From Naresh' where id = 'e1'");
        copied();

        assertThat(expense("e1")).containsEntry("tenant_id", "t1").containsEntry("expense_date", java.sql.Date.valueOf(DAY))
                .containsEntry("amount", new BigDecimal("592350.55")).containsEntry("description", "From Naresh")
                .containsEntry("detail", "Pellets").containsEntry("batch_id", "b1").containsEntry("batch_name", "Batch 818a")
                .containsEntry("source", "IMPORT").containsEntry("needs_review", false).containsEntry("version", 0L);
        assertThat(finance.queryForMap("select * from finance.payments")).containsEntry("expense_id", "e1")
                .containsEntry("tenant_id", "t1").containsEntry("payment_date", java.sql.Date.valueOf(DAY))
                .containsEntry("amount", new BigDecimal("592350.55")).containsEntry("version", 0L);
    }

    @Test
    void aNegativeAmountStaysNegativeAndSettled() {
        expenditure("e1", "t1", DAY, "ADVANCE", "From Advance", "Employee_Advance", "-7000");
        copied();
        assertThat(expense("e1")).containsEntry("amount", new BigDecimal("-7000.00"));
        assertThat(sum("select sum(amount) from finance.payments")).isEqualByComparingTo("-7000");
    }

    @Test
    void whatIsLabelledNotPaidIsOwedAndNeedsReview() {
        expenditure("e1", "t1", DAY, "LEASE", "Not Paid", "LEASE", "1624700");
        expenditure("e2", "t1", DAY, " not paid", "Feed", "Feed", "10");
        expenditure("e3", "t1", DAY, "FEED", "Feed", "NOT PAID", "10");
        copied();
        assertThat(expense("e1")).containsEntry("type", "LEASE").containsEntry("needs_review", true);
        assertThat(count("finance.payments")).isZero();
    }

    /** Finance refuses such a date, so the farm has to decide what it is. */
    @Test
    void aDateStillToComeNeedsReview() {
        expenditure("e1", "t1", today().plusDays(40).toString(), "LEASE", "Lease", "Lease", "10");
        expenditure("e2", "t1", today().toString(), "LEASE", "Lease", "Lease", "10");
        copied();
        assertThat(expense("e1")).containsEntry("needs_review", true);
        assertThat(expense("e2")).containsEntry("needs_review", false);
    }

    @Test
    void aMissingAmountBecomesZeroAndNeedsReview() {
        expenditure("e1", "t1", DAY, "FEED", "Feed", "Feed", null);
        copied();
        assertThat(expense("e1")).containsEntry("amount", new BigDecimal("0.00")).containsEntry("needs_review", true);
        assertThat(count("finance.payments")).isZero();
    }

    @Test
    void aBatchThatIsGoneOrBelongsToAnotherFarmIsUnknown() {
        batch("other", "t2", "Not ours");
        expenditure("e1", "t1", DAY, "FEED", "Feed", "Feed", "1");
        expenditure("e2", "t1", DAY, "FEED", "Feed", "Feed", "1");
        expenditure("e3", "t1", DAY, "FEED", "Feed", "Feed", "1");
        api.update("update public.expenditures set batch_id = 'gone' where id = 'e1'");
        api.update("update public.expenditures set batch_id = 'other' where id = 'e2'");
        api.update("update public.expenditures set batch_id = '' where id = 'e3'");
        copied();
        assertThat(expense("e1")).containsEntry("batch_id", "gone").containsEntry("batch_name", "Unknown batch")
                .containsEntry("needs_review", true);
        assertThat(expense("e2")).containsEntry("batch_name", "Unknown batch").containsEntry("needs_review", true);
        assertThat(expense("e3")).containsEntry("batch_id", null).containsEntry("batch_name", null)
                .containsEntry("needs_review", false);
    }

    // --- what stops it ---

    @Test
    void aMissingDateStopsTheCopyAndListsTheIds() {
        expenditure("fine", "t1", DAY, "FEED", "Feed", "Feed", "1");
        expenditure("dateless-1", "t1", null, "FEED", "Feed", "Feed", "1");
        expenditure("dateless-2", "t2", null, "FEED", "Feed", "Feed", "1");
        refused("no date", "dateless-1", "dateless-2");
        assertThat(count("finance.expenses")).isZero();
    }

    @Test
    void anAmountThatWouldHaveToBeRoundedStopsTheCopy() {
        expenditure("thirds", "t1", DAY, "FEED", "Feed", "Feed", "33.333");
        refused("thirds");
        api.update("update public.expenditures set amount = 'NaN'");
        refused("thirds");
        // What adding in floating point leaves behind is not a third decimal
        api.update("update public.expenditures set amount = 0.1::float8 + 0.2::float8");
        copied();
        assertThat(expense("thirds")).containsEntry("amount", new BigDecimal("0.30"));
    }

    @Test
    void wrongFiguresOfWorkersStopTheCopy() {
        employee("w1", "t1", "Ravi", "40000.005", "0", "Active");
        refused("w1");
        api.update("update public.employees set salary = 40000, advance_taken = -1");
        refused("w1");
        api.update("update public.employees set advance_taken = 0");
        salaryPayment("p1", "t1", "w1", null, null, "40000", "0", "0");
        refused("p1");
        api.update("update public.salary_payments set month = '2026-13'");
        refused("p1");
        assertThat(count("finance.employees")).isZero();
    }

    @Test
    void theFarmsTimeZoneIsNeeded() {
        ExecResult result = database.copy();
        assertThat(result.getExitCode()).isNotZero();
        assertThat(result.getStdout()).contains("Usage");
        assertThat(database.copy("-v", "time_zone=Nowhere/Town").getExitCode()).isNotZero();
    }

    // --- workers ---

    @Test
    void aWorkerKeepsTheirDetailsAndOwesTheAdvanceFromBefore() {
        employee("w1", "t1", " Ravi ", "40000", "15000", "Active");
        employee("w2", "t1", "Sita", null, null, null);
        api.update("update public.employees set role = 'Feeder', joined_date = '2025-06-01', whatsapp_number = '98480' "
                + "where id = 'w1'");
        copied();

        assertThat(worker("w1")).containsEntry("tenant_id", "t1").containsEntry("name", "Ravi")
                .containsEntry("role", "Feeder").containsEntry("monthly_salary", new BigDecimal("40000.00"))
                .containsEntry("joined_on", java.sql.Date.valueOf("2025-06-01")).containsEntry("left_on", null)
                .containsEntry("whatsapp_number", "98480").containsEntry("version", 0L);
        assertThat(worker("w2")).containsEntry("monthly_salary", new BigDecimal("0.00")).containsEntry("left_on", null);
        assertThat(finance.queryForMap("select * from finance.advances")).containsEntry("employee_id", "w1")
                .containsEntry("kind", "GIVEN").containsEntry("amount", new BigDecimal("15000.00"))
                .containsEntry("pre_switchover", true).containsEntry("tenant_id", "t1")
                .containsEntry("advance_date", java.sql.Date.valueOf(today()));
    }

    /** Else the overview would ask for their pay: it looks at this month and the one before. */
    @Test
    void anInactiveWorkerLeftBeforeLastMonthUnlessPaidLater() {
        YearMonth now = YearMonth.from(today());
        employee("w1", "t1", "Ravi", "40000", "0", " inactive ");
        employee("w2", "t1", "Sita", "40000", "0", "Inactive");
        salaryPayment("p2", "t1", "w2", now.minusMonths(1).atDay(28).toString(), now.minusMonths(1).toString(), "1", "0", "0");
        employee("w3", "t1", "Asha", "40000", "0", "Inactive");
        api.update("update public.employees set joined_date = ? where id = 'w3'", today().minusDays(1));
        ExecResult result = copied();

        assertThat(worker("w1")).containsEntry("left_on", java.sql.Date.valueOf(now.minusMonths(2).atEndOfMonth()));
        assertThat(worker("w2")).containsEntry("left_on", java.sql.Date.valueOf(now.minusMonths(1).atEndOfMonth()));
        assertThat((java.sql.Date) worker("w3").get("left_on")).isAfterOrEqualTo(java.sql.Date.valueOf(today().minusDays(1)));
        assertThat(result.getStdout()).contains("LAST WORKING DAY").contains("Sita");
    }

    // --- pay ---

    @Test
    void aSalaryPaymentBecomesASlipThatCoversItsMonthAndCostsNothing() {
        employee("w1", "t1", "Ravi", "40000", "0", "Active");
        salaryPayment("p1", "t1", "w1", "2026-02-03", "2026-01", "40000", "5000", "2000");
        salaryPayment("p2", "t1", "w1", "2026-02-28", null, "40000", null, null);
        copied();

        assertThat(finance.queryForMap("select * from finance.payslips where id = 'p1'")).containsEntry("employee_id", "w1")
                .containsEntry("tenant_id", "t1").containsEntry("month", java.sql.Date.valueOf("2026-01-01"))
                .containsEntry("base", new BigDecimal("40000.00")).containsEntry("bonus", new BigDecimal("2000.00"))
                .containsEntry("recovered", new BigDecimal("5000.00")).containsEntry("version", 0L);
        assertThat(finance.queryForList(
                "select source_id || ' ' || month from finance.work_coverage order by source_id", String.class))
                .containsExactly("p1 2026-01-01", "p2 2026-02-01");
        assertThat(count("finance.expenses")).isZero();
        assertThat(count("finance.advances")).isZero();
    }

    /** The farm app filed pay under the month it was handed over in, whatever month was chosen. */
    @Test
    void payHandedOverEarlyInAMonthIsForTheMonthBefore() {
        employee("w1", "t1", "Ravi", "40000", "0", "Active");
        salaryPayment("early", "t1", "w1", "2026-07-15", "2026-07", "40000", "0", "0");
        salaryPayment("late", "t1", "w1", "2026-08-16", "2026-08", "40000", "0", "0");
        salaryPayment("new-year", "t1", "w1", "2026-01-01", null, "40000", "0", "0");
        salaryPayment("corrected", "t1", "w1", "2026-04-02", "2026-02", "40000", "0", "0");
        ExecResult result = copied();
        assertThat(finance.queryForList("select id || ' ' || month from finance.payslips order by month", String.class))
                .containsExactly("new-year 2025-12-01", "corrected 2026-02-01", "early 2026-06-01", "late 2026-08-01");
        assertThat(result.getStdout().split("PAID EARLY IN A MONTH")[1].split("rows\\)")[0])
                .contains("early", "new-year").doesNotContain("late").doesNotContain("corrected");
    }

    @Test
    void theSamePayTwiceIsKeptAndTheMonthCoveredOnce() {
        employee("w1", "t1", "Ravi", "40000", "0", "Active");
        salaryPayment("p2", "t1", "w1", "2026-02-04", "2026-01", "40000", "0", "0");
        salaryPayment("p1", "t1", "w1", "2026-02-05", "2026-01", "40000", "0", "0");
        ExecResult result = copied();
        assertThat(count("finance.payslips")).isEqualTo(2);
        assertThat(finance.queryForList("select source_id from finance.work_coverage", String.class)).containsExactly("p2");
        assertThat(result.getStdout()).contains("PAID MORE THAN ONCE").contains("p1");
    }

    /** The farm app let employees be removed while their payments stayed. */
    @Test
    void aPaymentToAWorkerWhoIsGoneKeepsItsHistory() {
        salaryPayment("p1", "t1", "gone", "2026-01-30", "2026-01", "24000", "0", "0");
        salaryPayment("p2", "t1", "gone", "2026-02-27", "2026-02", "25000", "0", "0");
        ExecResult result = copied();
        assertThat(worker("gone")).containsEntry("name", "Unknown worker").containsEntry("tenant_id", "t1")
                .containsEntry("monthly_salary", new BigDecimal("25000.00"))
                .containsEntry("left_on", java.sql.Date.valueOf(YearMonth.from(today()).minusMonths(2).atEndOfMonth()));
        assertThat(count("finance.work_coverage")).isEqualTo(2);
        assertThat(result.getStdout()).contains("LAST WORKING DAY").contains("Unknown worker");
    }

    @Test
    void aWorkerWhoIsGoneIsNeverSharedByTwoFarms() {
        salaryPayment("p1", "t1", "gone", "2026-01-30", "2026-01", "24000", "0", "0");
        salaryPayment("p2", "t2", "gone", "2026-01-30", "2026-01", "24000", "0", "0");
        refused("another farm", "p1", "p2");
    }

    @Test
    void paymentsWithoutASalaryExpenseThatMonthOrTheNextAreListed() {
        employee("w1", "t1", "Ravi", "40000", "0", "Active");
        salaryPayment("in-books", "t1", "w1", "2026-01-30", "2026-01", "40000", "0", "0");
        salaryPayment("missing", "t1", "w1", "2026-05-30", "2026-05", "40000", "0", "0");
        expenditure("e1", "t1", "2026-02-02", "SALARY", "Salary", "Ravi", "40000");
        expenditure("e2", "t2", "2026-05-30", "SALARY", "Salary", "Someone else's", "40000");
        assertThat(copied().getStdout()).contains("NO SALARY EXPENSE").contains("missing").doesNotContain("in-books");
    }

    // --- as a whole ---

    @Test
    void farmsStayApart() {
        for (String farm : List.of("t1", "t2")) {
            expenditure("e-" + farm, farm, DAY, "FEED", "Feed", "Feed", "10");
            employee("w-" + farm, farm, "Ravi", "1", "5", "Active");
            salaryPayment("p-" + farm, farm, "w-" + farm, "2026-01-30", "2026-01", "1", "0", "0");
        }
        copied();
        for (String table : List.of("expenses", "payments", "employees", "advances", "payslips", "work_coverage")) {
            assertThat(finance.queryForList("select tenant_id from finance." + table + " order by 1", String.class))
                    .as(table).containsExactly("t1", "t2");
        }
    }

    @Test
    void aSecondRunAddsOnlyWhatIsNewAndLeavesWhatTheFarmChanged() {
        employee("w1", "t1", "Ravi", "40000", "15000", "Active");
        salaryPayment("p1", "t1", "w1", "2026-01-30", "2026-01", "40000", "0", "0");
        expenditure("e1", "t1", DAY, "Testing", "Other", "x", "10");
        copied();
        finance.update("update finance.expenses set type = 'WATER', needs_review = false, version = 1 where id = 'e1'");
        finance.update("update finance.employees set monthly_salary = 45000 where id = 'w1'");
        List<Map<String, Object>> before = everything();

        copied();
        assertThat(everything()).isEqualTo(before);

        expenditure("e2", "t1", DAY, "FEED", "Feed", "Feed", "20");
        copied();
        assertThat(count("finance.expenses")).isEqualTo(2);
        assertThat(count("finance.payments")).isEqualTo(2);
    }

    /** The farm has begun in finance: a copied expense corrected there still equals what it was copied from. */
    @Test
    void correctionsMadeInFinanceAreNoDifference() {
        expenditure("e1", "t1", DAY, "FEED", "Feed", "Feed", "10");
        copied();
        finance.update("""
                insert into finance.expenses (id, tenant_id, expense_date, type, amount, source, recovered_amount, reversal_of,
                    needs_review, created_at, created_by, version)
                select 'r1', tenant_id, expense_date, type, -amount, source, 0, id, false, now(), 'ravi', 0
                from finance.expenses where id = 'e1'""");
        finance.update("update finance.expenses set reversed_by_id = 'r1' where id = 'e1'");
        copied();
    }

    @Test
    void aDifferenceBetweenOldAndNewCopiesNothing() {
        expenditure("e1", "t1", DAY, "FEED", "Feed", "Feed", "10");
        copied();
        expenditure("e2", "t1", DAY, "FEED", "Feed", "Feed", "20");
        api.update("update public.expenditures set amount = 11 where id = 'e1'");
        refused("t1", "2026-03", "31", "30");
        assertThat(count("finance.expenses")).isEqualTo(1);

        api.update("delete from public.expenditures where id = 'e1'");
        refused("t1", "2026-03");
    }

    @Test
    void aDifferenceInPayOrAdvancesCopiesNothing() {
        employee("w1", "t1", "Ravi", "40000", "15000", "Active");
        salaryPayment("p1", "t1", "w1", "2026-01-30", "2026-01", "40000", "0", "0");
        copied();
        api.update("update public.salary_payments set bonus = 1");
        refused("pay, farm t1", "40001", "40000");
        api.update("update public.salary_payments set bonus = 0");
        api.update("update public.employees set advance_taken = 14000");
        refused("advances, farm t1", "14000", "15000");
    }

    // --- helpers ---

    private static LocalDate today() {
        return LocalDate.now(ZoneId.of(ZONE));
    }

    private static ExecResult copied() {
        ExecResult result = database.copy("-v", "time_zone=" + ZONE);
        assertThat(result.getExitCode()).as(result.getStderr()).isZero();
        return result;
    }

    private static void refused(String... why) {
        ExecResult result = database.copy("-v", "time_zone=" + ZONE);
        assertThat(result.getExitCode()).isNotZero();
        assertThat(result.getStderr()).contains(why);
    }

    private static void expenditure(String id, String tenant, String date, String macro, String category, String subType,
                                    String amount) {
        api.update("insert into public.expenditures (id, tenant_id, date, macro_investment, category, sub_type, amount) "
                + "values (?, ?, ?::date, ?, ?, ?, ?::float8)", id, tenant, date, macro, category, subType, amount);
    }

    private static void batch(String id, String tenant, String name) {
        api.update("insert into public.batches (id, tenant_id, name) values (?, ?, ?)", id, tenant, name);
    }

    private static void employee(String id, String tenant, String name, String salary, String advance, String status) {
        api.update("insert into public.employees (id, tenant_id, name, salary, advance_taken, status) "
                + "values (?, ?, ?, ?::float8, ?::float8, ?)", id, tenant, name, salary, advance, status);
    }

    private static void salaryPayment(String id, String tenant, String employee, String date, String month, String base,
                                      String deducted, String bonus) {
        api.update("insert into public.salary_payments (id, tenant_id, employee_id, date, month, base_salary, "
                + "advance_deduction, bonus) values (?, ?, ?, ?::date, ?, ?::float8, ?::float8, ?::float8)",
                id, tenant, employee, date, month, base, deducted, bonus);
    }

    private static Map<String, Object> expense(String id) {
        return finance.queryForMap("select * from finance.expenses where id = ?", id);
    }

    private static Map<String, Object> worker(String id) {
        return finance.queryForMap("select * from finance.employees where id = ?", id);
    }

    private static BigDecimal sum(String sql) {
        return finance.queryForObject(sql, BigDecimal.class);
    }

    private static long count(String table) {
        return finance.queryForObject("select count(*) from " + table, Long.class);
    }

    private static List<Map<String, Object>> everything() {
        List<Map<String, Object>> all = new ArrayList<>();
        for (String table : List.of("expenses", "payments", "employees", "advances", "payslips", "work_coverage")) {
            all.addAll(finance.queryForList("select * from finance." + table + " order by id"));
        }
        return all;
    }
}
