package com.aquagrow.finance.service;

import com.aquagrow.finance.exception.BusinessException;
import com.aquagrow.finance.model.Expense;
import com.aquagrow.finance.model.ExpenseSource;
import com.aquagrow.finance.model.ExpenseType;
import com.aquagrow.finance.model.PaymentMethod;
import com.aquagrow.finance.repository.ExpenseRepository;
import com.aquagrow.finance.security.Caller;
import com.aquagrow.finance.security.CallerContext;
import com.aquagrow.finance.service.ExpenseService.NewExpense;
import com.aquagrow.finance.support.PostgresTest;
import com.aquagrow.finance.support.TestClock;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

import static com.aquagrow.finance.support.Expenses.expense;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@PostgresTest
@Import({ExpenseService.class, TestClock.Config.class})
class ExpenseServiceTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 27);

    @Autowired ExpenseService service;
    @Autowired ExpenseRepository expenses;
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
        return expense(ExpenseType.FEED, TODAY, amount);
    }

    private static NewExpense feedOn(LocalDate date) {
        return expense(ExpenseType.FEED, date, "100");
    }

    @Test
    void anEnteredExpenseIsKeptWithWhoAndWhen() {
        Expense entered = service.enter(new NewExpense(TODAY, ExpenseType.FEED, " Pellets ", new BigDecimal("59500.5"),
                "20 bags", "Sri Feeds", "b1", "Batch 818a"));

        Expense stored = expenses.findById(entered.getId()).orElseThrow();
        assertThat(stored.getTenantId()).isEqualTo("t1");
        assertThat(stored.getDate()).isEqualTo(TODAY);
        assertThat(stored.getType()).isEqualTo(ExpenseType.FEED);
        assertThat(stored.getDetail()).isEqualTo("Pellets");
        assertThat(stored.getAmount()).isEqualTo(new BigDecimal("59500.50"));
        assertThat(stored.getPayee()).isEqualTo("Sri Feeds");
        assertThat(stored.getBatchId()).isEqualTo("b1");
        assertThat(stored.getBatchName()).isEqualTo("Batch 818a");
        assertThat(stored.getSource()).isEqualTo(ExpenseSource.ENTERED);
        assertThat(stored.getRecoveredAmount()).isEqualByComparingTo("0");
        assertThat(stored.isNeedsReview()).isFalse();
        assertThat(stored.getCreatedBy()).isEqualTo("ravi");
        assertThat(stored.getCreatedAt()).isEqualTo(clock.instant());
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"0", "0.00", "-1", "10.005", "1000000000000"})
    void anAmountThatIsNotPlainRupeesIsRefused(String amount) {
        assertThatThrownBy(() -> service.enter(feed(amount))).isInstanceOf(BusinessException.class);
        assertThat(expenses.count()).isZero();
    }

    @Test
    void trailingZerosAreNotExtraDecimals() {
        assertThat(service.enter(feed("10.5000")).getAmount()).isEqualTo(new BigDecimal("10.50"));
        assertThat(service.enter(feed("999999999999.99")).getAmount()).isEqualByComparingTo("999999999999.99");
    }

    @Test
    void aDateAfterTodayIsRefused() {
        assertThatThrownBy(() -> service.enter(feedOn(TODAY.plusDays(1)))).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.enter(feedOn(null))).isInstanceOf(BusinessException.class);
        service.enter(feedOn(TODAY));
    }

    /** Today is the farm's day, not UTC's. */
    @Test
    void justAfterMidnightOnTheFarmTheNewDayCanBeEntered() {
        clock.set(Instant.parse("2026-12-31T19:00:00Z"));

        service.enter(feedOn(LocalDate.of(2027, 1, 1)));

        assertThat(expenses.count()).isOne();
    }

    @Test
    void missingOrOverlongTextIsRefusedWithAMessage() {
        assertThatThrownBy(() -> service.enter(expense(null, TODAY, "1"))).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.enter(new NewExpense(TODAY, ExpenseType.FEED, "x".repeat(256),
                BigDecimal.ONE, null, null, null, null))).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.enter(new NewExpense(TODAY, ExpenseType.FEED, null,
                BigDecimal.ONE, "x".repeat(2001), null, null, null))).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.enter(new NewExpense(TODAY, ExpenseType.FEED, null,
                BigDecimal.ONE, null, null, "b1", " "))).isInstanceOf(BusinessException.class);
    }

    @Test
    void otherServicesMayPostFutureAndNegativeExpenses() {
        Expense lease = service.post(expense(ExpenseType.LEASE, LocalDate.of(2027, 7, 1), "592350"),
                ExpenseSource.LEASE, "i1", BigDecimal.ZERO);
        Expense recovery = service.post(expense(ExpenseType.EMPLOYEE_ADVANCE, TODAY, "-5000"),
                ExpenseSource.SALARY, "p1", new BigDecimal("-5000"));

        assertThat(lease.getSource()).isEqualTo(ExpenseSource.LEASE);
        assertThat(lease.getSourceId()).isEqualTo("i1");
        assertThat(recovery.getAmount()).isEqualByComparingTo("-5000");
        assertThat(recovery.getRecoveredAmount()).isEqualByComparingTo("-5000");
    }

    @Test
    void aPostedExpenseCannotRecoverMoreThanItsAmount() {
        for (String recovered : new String[] {"42000.01", "-1", "0.001"}) {
            assertThatThrownBy(() -> service.post(expense(ExpenseType.SALARY, TODAY, "42000"), ExpenseSource.SALARY,
                    "p1", new BigDecimal(recovered))).as(recovered).isInstanceOf(BusinessException.class);
        }
    }

    /** What a date field holds while its year is being typed. Such an expense would be in no month anyone looks at. */
    @Test
    void aYearThatCannotBeMeantIsRefused() {
        assertThatThrownBy(() -> service.enter(feedOn(LocalDate.of(26, 12, 1)))).isInstanceOf(BusinessException.class);
        Expense bill = service.enter(feedOn(LocalDate.of(2000, 1, 1)));
        assertThatThrownBy(() -> service.pay(bill.getId(), new ExpenseService.NewPayment(LocalDate.of(26, 12, 1),
                PaymentMethod.CASH, BigDecimal.ONE))).isInstanceOf(BusinessException.class);
    }
}
