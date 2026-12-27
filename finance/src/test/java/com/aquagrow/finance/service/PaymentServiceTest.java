package com.aquagrow.finance.service;

import com.aquagrow.finance.dto.ExpenseDetail;
import com.aquagrow.finance.dto.ExpenseFilter;
import com.aquagrow.finance.dto.ExpenseResponse;
import com.aquagrow.finance.dto.ExpenseSummary;
import com.aquagrow.finance.exception.BusinessException;
import com.aquagrow.finance.model.Expense;
import com.aquagrow.finance.model.ExpenseSource;
import com.aquagrow.finance.model.ExpenseStatus;
import com.aquagrow.finance.model.ExpenseType;
import com.aquagrow.finance.model.Payment;
import com.aquagrow.finance.model.PaymentMethod;
import com.aquagrow.finance.security.Caller;
import com.aquagrow.finance.security.CallerContext;
import com.aquagrow.finance.service.ExpenseService.NewExpense;
import com.aquagrow.finance.service.ExpenseService.NewPayment;
import com.aquagrow.finance.support.PostgresTest;
import com.aquagrow.finance.support.TestClock;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import static com.aquagrow.finance.support.Expenses.expense;
import static com.aquagrow.finance.support.Race.race;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@PostgresTest
@Import({ExpenseService.class, ExpenseReportService.class, TestClock.Config.class})
class PaymentServiceTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 27);
    private static final LocalDate DEC_1 = LocalDate.of(2026, 12, 1);
    private static final LocalDate DEC_31 = LocalDate.of(2026, 12, 31);

    @Autowired ExpenseService service;
    @Autowired ExpenseReportService reports;
    @Autowired TestClock clock;
    @Autowired JdbcTemplate jdbc;

    @BeforeEach
    void start() {
        jdbc.update("delete from finance.payments");
        jdbc.update("delete from finance.expenses");
        clock.set(Instant.parse("2026-12-27T06:00:00Z"));
        CallerContext.set(new Caller("t1", null, "ravi"));
    }

    @AfterEach
    void signOut() {
        CallerContext.clear();
    }

    private static NewExpense feed(String amount) {
        return expense(ExpenseType.FEED, DEC_1, amount);
    }

    private static NewPayment bank(String amount) {
        return new NewPayment(TODAY, PaymentMethod.BANK, new BigDecimal(amount));
    }

    private ExpenseResponse now(Expense e) {
        return reports.detail(e.getId()).expense();
    }

    private ExpenseSummary december() {
        return reports.summary(DEC_1, DEC_31, null);
    }

    private static NewPayment cash(String amount) {
        return new NewPayment(TODAY, PaymentMethod.CASH, new BigDecimal(amount));
    }

    @Test
    void anExpenseGoesFromUnpaidToPartPaidToPaid() {
        Expense bill = service.enter(feed("65000"));
        assertThat(now(bill).status()).isEqualTo(ExpenseStatus.UNPAID);

        Payment first = service.pay(bill.getId(), bank("25000"));
        assertThat(first.getCreatedBy()).isEqualTo("ravi");
        assertThat(now(bill).status()).isEqualTo(ExpenseStatus.PART_PAID);
        assertThat(now(bill).settled()).isEqualByComparingTo("25000");
        assertThat(now(bill).due()).isEqualByComparingTo("40000");

        service.pay(bill.getId(), cash("40000"));
        assertThat(now(bill).status()).isEqualTo(ExpenseStatus.PAID);
        assertThat(december().spent()).isEqualByComparingTo("65000");
        assertThat(december().settled()).isEqualByComparingTo("65000");
        assertThat(december().due()).isEqualByComparingTo("0");
        assertThat(reports.entries(DEC_1, DEC_31, null)).singleElement()
                .extracting(ExpenseResponse::due).isEqualTo(new BigDecimal("0.00"));
    }

    @Test
    void moreThanIsDueIsRefused() {
        Expense bill = service.enter(feed("65000"));
        service.pay(bill.getId(), bank("25000"));

        assertThatThrownBy(() -> service.pay(bill.getId(), bank("40000.01"))).isInstanceOf(BusinessException.class);
        for (String amount : new String[] {"0", "-1", "1.005"}) {
            assertThatThrownBy(() -> service.pay(bill.getId(), bank(amount))).as(amount)
                    .isInstanceOf(BusinessException.class);
        }
        assertThat(now(bill).due()).isEqualByComparingTo("40000");
    }

    /** What a recovered advance settles cannot be paid again. */
    @Test
    void aRecoveredAdvanceCountsAsSettled() {
        Expense salary = service.post(expense(ExpenseType.SALARY, DEC_1, "42000"), ExpenseSource.SALARY, "p1",
                new BigDecimal("5000"));

        assertThatThrownBy(() -> service.pay(salary.getId(), bank("37000.01"))).isInstanceOf(BusinessException.class);
        service.pay(salary.getId(), bank("37000"));

        assertThat(now(salary).status()).isEqualTo(ExpenseStatus.PAID);
        assertThat(december().settled()).isEqualByComparingTo("42000");
    }

    @RepeatedTest(5)
    void ofTwoPaymentsRacingForTheLastRupeesOneIsRefused() throws Exception {
        Expense bill = service.enter(feed("65000"));
        service.pay(bill.getId(), bank("25000"));

        var results = race(() -> service.pay(bill.getId(), bank("40000")), () -> service.pay(bill.getId(), cash("40000")));

        assertThat(results).filteredOn(r -> r.succeeded()).hasSize(1);
        assertThat(results).filteredOn(r -> !r.succeeded()).singleElement()
                .satisfies(r -> assertThat(r.error()).isInstanceOf(BusinessException.class));
        assertThat(now(bill).due()).isEqualByComparingTo("0");
    }

    @Test
    void aPaymentNeedsADateNotAfterTodayAndAMethod() {
        Expense bill = service.enter(feed("100"));

        for (NewPayment wrong : List.of(new NewPayment(TODAY.plusDays(1), PaymentMethod.CASH, BigDecimal.TEN),
                new NewPayment(null, PaymentMethod.CASH, BigDecimal.TEN), new NewPayment(TODAY, null, BigDecimal.TEN),
                new NewPayment(TODAY, PaymentMethod.CASH, null))) {
            assertThatThrownBy(() -> service.pay(bill.getId(), wrong)).isInstanceOf(BusinessException.class);
        }
    }

    /** The clock stands still here, so only the order rule can put the reversal last. */
    @RepeatedTest(5)
    void aReversedPaymentIsDueAgainAndStaysInTheHistory() {
        Expense bill = service.enter(feed("100"));
        Payment payment = service.pay(bill.getId(), bank("60"));

        Payment reversal = service.reversePayment(payment.getId(), "Wrong bill");

        assertThat(reversal.getAmount()).isEqualByComparingTo("-60");
        assertThat(reversal.getDate()).isEqualTo(payment.getDate());
        assertThat(now(bill).status()).isEqualTo(ExpenseStatus.UNPAID);
        ExpenseDetail detail = reports.detail(bill.getId());
        assertThat(detail.payments()).hasSize(2);
        assertThat(detail.payments().getFirst().reversed()).isTrue();
        assertThat(detail.payments().getLast().reason()).isEqualTo("Wrong bill");
        service.pay(bill.getId(), bank("100"));
        assertThat(now(bill).status()).isEqualTo(ExpenseStatus.PAID);
    }

    @Test
    void aPaymentIsReversedOnceAndWithAReason() throws Exception {
        Expense bill = service.enter(feed("100"));
        Payment payment = service.pay(bill.getId(), bank("60"));
        assertThatThrownBy(() -> service.reversePayment(payment.getId(), " ")).isInstanceOf(BusinessException.class);

        var results = race(() -> service.reversePayment(payment.getId(), "a"),
                () -> service.reversePayment(payment.getId(), "b"));

        assertThat(results).filteredOn(r -> r.succeeded()).hasSize(1);
        Payment reversal = (Payment) results.stream().filter(r -> r.succeeded()).findFirst().orElseThrow().value();
        assertThatThrownBy(() -> service.reversePayment(payment.getId(), "x")).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.reversePayment(reversal.getId(), "x")).isInstanceOf(BusinessException.class);
        assertThat(now(bill).due()).isEqualByComparingTo("100");
    }

    @Test
    void anInstalmentCanBePaidBeforeItIsDue() {
        Expense lease = service.post(expense(ExpenseType.LEASE, LocalDate.of(2027, 1, 1), "500"), ExpenseSource.LEASE,
                "i1", BigDecimal.ZERO);
        assertThat(now(lease).status()).isEqualTo(ExpenseStatus.UPCOMING);
        service.pay(lease.getId(), bank("200"));
        assertThat(now(lease).status()).isEqualTo(ExpenseStatus.UPCOMING);
        assertThat(december().settled()).isEqualByComparingTo("0");

        service.pay(lease.getId(), bank("300"));

        assertThat(now(lease).status()).isEqualTo(ExpenseStatus.PAID);
        assertThat(december().upcoming()).isEqualByComparingTo("500");
    }

    /** The filter is SQL and the shown status is Java: they must agree for every status. */
    @Test
    void theListFiltersByTheStatusItShows() {
        service.enter(feed("1"));
        service.pay(service.enter(feed("2")).getId(), bank("1"));
        service.pay(service.enter(feed("3")).getId(), bank("3"));
        service.cancel(service.enter(feed("4")).getId(), "Twice");
        Expense later = service.post(expense(ExpenseType.LEASE, LocalDate.of(2027, 1, 1), "5"), ExpenseSource.LEASE,
                "i1", BigDecimal.ZERO);
        service.pay(later.getId(), bank("1"));
        service.post(expense(ExpenseType.SALARY, DEC_1, "6"), ExpenseSource.SALARY, "p1", new BigDecimal("6"));

        for (ExpenseStatus status : ExpenseStatus.values()) {
            var items = reports.list(new ExpenseFilter(null, null, null, null, status, null, null), 0, 50).items();
            assertThat(items).as(status.name()).hasSize(status == ExpenseStatus.PAID ? 2 : 1)
                    .allMatch(e -> e.status() == status);
        }
        assertThat(reports.list(new ExpenseFilter(null, null, null, null, null, null, null), 0, 50).total()).isEqualTo(5);
    }
}
