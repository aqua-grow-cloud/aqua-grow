package com.aquagrow.finance.service;

import com.aquagrow.finance.dto.ExpenseResponse;
import com.aquagrow.finance.dto.ExpenseSummary;
import com.aquagrow.finance.model.ExpenseSource;
import com.aquagrow.finance.model.ExpenseType;
import com.aquagrow.finance.security.Caller;
import com.aquagrow.finance.security.CallerContext;
import com.aquagrow.finance.support.PostgresTest;
import com.aquagrow.finance.support.TestClock;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

import static com.aquagrow.finance.support.Expenses.expense;
import static com.aquagrow.finance.support.Expenses.inBatch;
import static org.assertj.core.api.Assertions.assertThat;

@PostgresTest
@Import({ExpenseService.class, ExpenseReportService.class, TestClock.Config.class})
class ExpenseReportServiceTest {

    private static final LocalDate DEC_1 = LocalDate.of(2026, 12, 1);
    private static final LocalDate DEC_31 = LocalDate.of(2026, 12, 31);
    private static final LocalDate JAN_1 = LocalDate.of(2027, 1, 1);
    private static final LocalDate JAN_31 = LocalDate.of(2027, 1, 31);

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

    private void postLease(LocalDate date, String amount) {
        service.post(expense(ExpenseType.LEASE, date, amount), ExpenseSource.LEASE, "i1", BigDecimal.ZERO);
    }

    @Test
    void anInstalmentIsSpentFromItsDayOnTheFarmsCalendar() {
        postLease(JAN_1, "592350.00");

        clock.set(Instant.parse("2026-12-31T19:00:00Z"));   // 00:30 on 1 January on the farm
        assertThat(reports.summary(JAN_1, JAN_31, null).spent()).isEqualByComparingTo("592350");
        assertThat(reports.summary(JAN_1, JAN_31, null).upcoming()).isZero();

        clock.set(Instant.parse("2026-12-31T18:00:00Z"));   // 23:30 on 31 December
        assertThat(reports.summary(DEC_1, JAN_31, null).spent()).isZero();
        assertThat(reports.summary(DEC_1, DEC_31, null).upcoming()).isEqualByComparingTo("592350");
        assertThat(reports.entries(DEC_1, JAN_31, null)).isEmpty();
    }

    @Test
    void theSummaryCoversTheRangeAndTheBatch() {
        service.enter(expense(ExpenseType.FEED, DEC_1.minusDays(1), "1"));
        service.enter(expense(ExpenseType.FEED, DEC_1, "10.10"));
        service.enter(inBatch(expense(ExpenseType.SEED, LocalDate.of(2026, 12, 27), "100.20"), "b1"));

        assertThat(reports.summary(DEC_1, DEC_31, null).spent()).isEqualByComparingTo("110.30");
        assertThat(reports.summary(DEC_1, DEC_31, "b1").spent()).isEqualByComparingTo("100.20");
        assertThat(reports.summary(null, null, null).spent()).isEqualByComparingTo("111.30");
        assertThat(reports.summary(DEC_1, DEC_31, "other"))
                .isEqualTo(new ExpenseSummary(money("0"), money("0"), money("0"), money("0")));
    }

    private static BigDecimal money(String amount) {
        return new BigDecimal(amount).setScale(2);
    }

    @Test
    void aRecoveredAdvanceSettlesItsPart() {
        service.post(expense(ExpenseType.SALARY, DEC_1, "42000"), ExpenseSource.SALARY, "p1", new BigDecimal("5000"));

        ExpenseSummary summary = reports.summary(DEC_1, DEC_31, null);
        assertThat(summary.settled()).isEqualByComparingTo("5000");
        assertThat(summary.due()).isEqualByComparingTo("37000");
        ExpenseResponse entry = reports.entries(DEC_1, DEC_31, null).getFirst();
        assertThat(entry.settled()).isEqualByComparingTo("5000");
        assertThat(entry.due()).isEqualByComparingTo("37000");
    }

    @Test
    void theEntriesAddUpToTheSummary() {
        for (int day = 1; day <= 5; day++) {
            service.enter(expense(ExpenseType.POWER, LocalDate.of(2026, 12, day), "0.10"));
        }

        BigDecimal total = reports.entries(DEC_1, DEC_31, null).stream().map(ExpenseResponse::amount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        assertThat(total).isEqualByComparingTo("0.50").isEqualByComparingTo(reports.summary(DEC_1, DEC_31, null).spent());
    }

    @Test
    void anotherFarmsMoneyIsInNoTotal() {
        service.enter(expense(ExpenseType.FEED, DEC_1, "100"));
        postLease(JAN_1, "50");
        signIn("t2");

        assertThat(reports.summary(DEC_1, JAN_31, null).spent()).isZero();
        assertThat(reports.summary(DEC_1, JAN_31, null).upcoming()).isZero();
        assertThat(reports.entries(null, null, null)).isEmpty();
    }
}
