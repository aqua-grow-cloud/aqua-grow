package com.aquagrow.finance.service;

import com.aquagrow.finance.dto.ExpenseResponse;
import com.aquagrow.finance.dto.ExpenseSummary;
import com.aquagrow.finance.exception.BusinessException;
import com.aquagrow.finance.model.Expense;
import com.aquagrow.finance.model.ExpenseSource;
import com.aquagrow.finance.model.ExpenseStatus;
import com.aquagrow.finance.model.ExpenseType;
import com.aquagrow.finance.model.PaymentMethod;
import com.aquagrow.finance.security.Caller;
import com.aquagrow.finance.security.CallerContext;
import com.aquagrow.finance.service.ExpenseService.NewExpense;
import com.aquagrow.finance.service.ExpenseService.NewPayment;
import com.aquagrow.finance.support.PostgresTest;
import com.aquagrow.finance.support.TestClock;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import static com.aquagrow.finance.support.Expenses.expense;
import static com.aquagrow.finance.support.Expenses.inBatch;
import static com.aquagrow.finance.support.Race.race;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@PostgresTest
@Import({ExpenseCsvService.class, ExpenseService.class, ExpenseReportService.class, TestClock.Config.class})
class ExpenseCsvServiceTest {

    private static final String HEADER = "Date,Type,Detail,Amount,Description,Payee,Batch,Paid,Method\n";
    private static final LocalDate DEC_1 = LocalDate.of(2026, 12, 1);

    @Autowired ExpenseCsvService csv;
    @Autowired ExpenseService service;
    @Autowired ExpenseReportService reports;
    @Autowired TestClock clock;
    @Autowired JdbcTemplate jdbc;

    @BeforeEach
    void start() {
        jdbc.update("delete from finance.payments");
        jdbc.update("delete from finance.expenses");
        clock.set(Instant.parse("2026-12-27T06:00:00Z"));
        signIn("t1");
    }

    @AfterEach
    void signOut() {
        CallerContext.clear();
    }

    private static void signIn(String tenant) {
        CallerContext.set(new Caller(tenant, null, "ravi"));
    }

    private List<ExpenseResponse> all() {
        return reports.entries(null, null, null);
    }

    private ExpenseResponse imported(String row) {
        assertThat(csv.importCsv(HEADER + row)).isOne();
        return all().getLast();
    }

    @Test
    void anExportImportedIntoAnEmptyFarmGivesEqualTotals() {
        Expense feed = service.enter(inBatch(expense(ExpenseType.FEED, DEC_1, "59500.50"), "b1"));
        service.pay(feed.getId(), new NewPayment(DEC_1, PaymentMethod.UPI, new BigDecimal("10000")));
        service.pay(feed.getId(), new NewPayment(DEC_1, PaymentMethod.UPI, new BigDecimal("0.50")));
        service.enter(new NewExpense(DEC_1, ExpenseType.SERVICE_COMPANY, "C:\\bills", BigDecimal.TEN,
                "line one\nline \"two\", తెలుగు", "'=odd", null, null));
        service.post(expense(ExpenseType.SALARY, DEC_1, "42000"), ExpenseSource.SALARY, "p1", new BigDecimal("5000"));
        Expense negative = service.post(expense(ExpenseType.OTHER, DEC_1, "-7000"), ExpenseSource.IMPORT, null,
                BigDecimal.ZERO);
        service.cancel(service.enter(expense(ExpenseType.WATER, DEC_1, "77")).getId(), "Twice");
        service.correct(negative.getId(), expense(ExpenseType.OTHER, DEC_1, "-7001"), "Typo");
        ExpenseSummary before = reports.summary(null, null, null);
        List<ExpenseResponse> original = all();
        String file = csv.export(null, null, null);
        signIn("t2");

        assertThat(csv.importCsv(file)).isEqualTo(4);

        assertThat(reports.summary(null, null, null)).isEqualTo(before);
        assertThat(all()).usingRecursiveFieldByFieldElementComparatorOnFields("date", "type", "detail", "amount",
                "settled", "due", "status", "description", "payee", "batchName").containsExactlyInAnyOrderElementsOf(original);
        assertThat(all()).allMatch(e -> e.source() == ExpenseSource.IMPORT && e.batchId() == null);
        assertThat(csv.export(null, null, null).lines().sorted()).containsExactlyElementsOf(file.lines()
                .map(l -> l.replace("\"5000.00\",\"\"", "\"5000.00\",\"Other\"")).sorted().toList());
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {"\"5,92,350\"|592350", "\"592,350.50\"|592350.50", "592350|592350",
            "₹592350|592350", "\"₹ 5,92,350\"|592350", "-7000|-7000", "\"-5,92,350\"|-592350", "0|0"}, quoteCharacter = '~')
    void amountsAreReadAsPeopleWriteThem(String written, String amount) {
        assertThat(imported("2026-12-01,Feed,," + written + ",,,,,").amount()).isEqualByComparingTo(amount);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "2026-12-01,Feed,,\"5,92,350.555\",,,,,", "2026-12-01,Feed,,\"5,92\",,,,,", "2026-12-01,Feed,,abc,,,,,",
            "2026-12-01,Feed,,1e3,,,,,", "2026-12-01,Feed,,,,,,,", "2026-12-01,Feeed,,1,,,,,", "2026-12-01,,,1,,,,,",
            "2026-12-28,Feed,,1,,,,,", "01/12/2026,Feed,,1,,,,,", "2026-02-30,Feed,,1,,,,,", ",Feed,,1,,,,,",
            "2026-12-01,Feed,,100,,,,101,Cash", "2026-12-01,Feed,,100,,,,-1,Cash", "2026-12-01,Feed,,100,,,,50,Barter",
            "2026-12-01,Feed,,1,,,,,,extra"})
    void aWrongRowStopsTheWholeImportAndIsNamed(String wrong) {
        String file = HEADER + "2026-12-01,Feed,,1,,,,,\n\n" + wrong + "\n2026-12-01,Feed,,1,,,,,\n";

        assertThatThrownBy(() -> csv.importCsv(file)).isInstanceOf(BusinessException.class)
                .hasMessageStartingWith("Row 4: ");

        assertThat(all()).isEmpty();
    }

    @Test
    void aFileThatIsNotThisTableIsRefused() {
        for (String file : new String[] {"", "\n", "a,b,c\n1,2,3\n", HEADER.replace("Payee,", "") + "2026-12-01,Feed\n",
                HEADER + "2026-12-01,Feed,,1,\"never closed"}) {
            assertThatThrownBy(() -> csv.importCsv(file)).as(file).isInstanceOf(BusinessException.class);
        }
        assertThat(all()).isEmpty();
    }

    @Test
    void typesAndMethodsAreReadByLabelOrNameInAnyCase() {
        assertThat(imported("2026-12-01,service company,,10,,,,10,bank transfer").status())
                .isEqualTo(ExpenseStatus.PAID);
        assertThat(all().getLast().type()).isEqualTo(ExpenseType.SERVICE_COMPANY);
        imported("2026-12-01,MEDICINE,,10,,,,4,upi");
        assertThat(jdbc.queryForList("select method from finance.payments order by method", String.class))
                .containsExactly("BANK", "UPI");
    }

    @Test
    void aByteOrderMarkWindowsLineEndsAndAnotherCaseAreAccepted() {
        assertThat(csv.importCsv("\uFEFF" + HEADER.toUpperCase().replace("\n", "\r\n")
                + "2026-12-01,Feed,,1,,,,,\r\n")).isOne();
        assertThat(csv.export(null, null, null)).startsWith("\uFEFF");
    }

    /** A spreadsheet runs a cell that starts like a formula. */
    @Test
    void aCellThatLooksLikeAFormulaIsExportedAsText() {
        for (String text : List.of("=1+1", "+91 98", "-x", "@me", "'=1", "'quoted")) {
            jdbc.update("delete from finance.expenses");
            service.enter(new NewExpense(DEC_1, ExpenseType.FEED, null, BigDecimal.ONE, text, null, null, null));

            String file = csv.export(null, null, null);

            assertThat(file).as(text).contains(text.equals("'quoted") ? "\"'quoted\"" : "\"'" + text + "\"");
            assertThat(imported(file.lines().skip(1).findFirst().orElseThrow()).description()).isEqualTo(text);
        }
    }

    @Test
    void negativeAmountsAreExportedAsNumbers() {
        service.post(expense(ExpenseType.OTHER, DEC_1, "-7000"), ExpenseSource.IMPORT, null, BigDecimal.ZERO);

        assertThat(csv.export(null, null, null)).contains("\"-7000.00\"").doesNotContain("'-");
    }

    @Test
    void theExportCoversTheChosenPeriodUpToTodayAndOnlyThisFarm() {
        service.enter(expense(ExpenseType.FEED, DEC_1, "11"));
        service.enter(expense(ExpenseType.FEED, DEC_1.minusDays(1), "22"));
        service.post(expense(ExpenseType.LEASE, LocalDate.of(2027, 1, 1), "33"), ExpenseSource.LEASE, "i", BigDecimal.ZERO);

        assertThat(csv.export(DEC_1, null, null)).contains("11.00").doesNotContain("22.00", "33.00");
        signIn("t2");
        assertThat(csv.export(null, null, null).lines()).hasSize(1);
    }

    /** After a lost answer people upload the file again; every cost would be counted twice. */
    @Test
    void theSameFileIsNotImportedTwiceWhileItsExpensesStand() throws Exception {
        String file = HEADER + "2026-12-01,Feed,,100,,,,,\n";

        var results = race(() -> csv.importCsv(file), () -> csv.importCsv(file));

        assertThat(results).filteredOn(r -> r.succeeded()).hasSize(1);
        assertThatThrownBy(() -> csv.importCsv("\uFEFF" + file)).isInstanceOf(BusinessException.class)
                .hasMessageContaining("already imported");
        Expense fixed = service.correct(all().getFirst().id(), expense(ExpenseType.FEED, DEC_1, "90"), "Typo");
        assertThatThrownBy(() -> csv.importCsv(file)).isInstanceOf(BusinessException.class);
        service.cancel(fixed.getId(), "Start again");
        assertThat(csv.importCsv(file)).isOne();
        signIn("t2");
        assertThat(csv.importCsv(file)).isOne();
    }
}
