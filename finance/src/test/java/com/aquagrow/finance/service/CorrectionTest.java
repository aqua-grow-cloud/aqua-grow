package com.aquagrow.finance.service;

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
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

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
class CorrectionTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 27);
    private static final LocalDate DEC_1 = LocalDate.of(2026, 12, 1);
    private static final LocalDate DEC_31 = LocalDate.of(2026, 12, 31);

    @Autowired ExpenseService service;
    @Autowired ExpenseReportService reports;
    @Autowired TestClock clock;
    @Autowired JdbcTemplate jdbc;
    @Autowired PlatformTransactionManager transactions;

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

    private Expense paidInFull(String amount) {
        Expense e = service.enter(feed(amount));
        service.pay(e.getId(), bank(amount));
        return e;
    }

    @Test
    void theReplacementKeepsThePayments() {
        Expense wrong = paidInFull("59500");

        Expense fixed = service.correct(wrong.getId(), feed("60000"), "Wrong bill");

        assertThat(now(fixed).settled()).isEqualByComparingTo("59500");
        assertThat(now(fixed).due()).isEqualByComparingTo("500");
        assertThat(now(wrong).status()).isEqualTo(ExpenseStatus.CANCELLED);
        assertThat(december().spent()).isEqualByComparingTo("60000");
        assertThat(december().settled()).isEqualByComparingTo("59500");
        assertThat(reports.entries(DEC_1, DEC_31, null)).extracting(ExpenseResponse::id)
                .containsExactly(fixed.getId());
        service.pay(fixed.getId(), bank("500"));
        assertThat(now(fixed).status()).isEqualTo(ExpenseStatus.PAID);
    }

    @Test
    void aPartlyPaidExpenseLosesNoPayment() {
        Expense bill = service.enter(feed("65000"));
        service.pay(bill.getId(), bank("10000"));
        Payment mistaken = service.pay(bill.getId(), bank("5000"));
        service.reversePayment(mistaken.getId(), "Typed twice");
        service.pay(bill.getId(), bank("15000"));

        Expense fixed = service.correct(bill.getId(), feed("25000"), "Fewer bags");

        assertThat(reports.detail(fixed.getId()).payments()).hasSize(4);
        assertThat(now(fixed).status()).isEqualTo(ExpenseStatus.PAID);
        assertThat(december().settled()).isEqualByComparingTo("25000");
    }

    /** The books are kept by adding rows: the sum of every row, reversals included, is the net. */
    @Test
    void theReversalIsOnTheOriginalDateAndNothingIsOverwritten() {
        Expense wrong = service.enter(expense(ExpenseType.FEED, LocalDate.of(2026, 11, 30), "100"));

        Expense fixed = service.correct(wrong.getId(), feed("90"), "Belongs to December");

        assertThat(jdbc.queryForList("select amount from finance.expenses where expense_date = '2026-11-30' "
                + "order by amount", BigDecimal.class)).containsExactly(new BigDecimal("-100.00"), new BigDecimal("100.00"));
        assertThat(jdbc.queryForObject("select sum(amount) from finance.expenses", BigDecimal.class))
                .isEqualByComparingTo("90");
        assertThat(fixed.getReplacesId()).isEqualTo(wrong.getId());
        assertThat(reports.summary(LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 30), null).spent()).isZero();
    }

    @Test
    void theHistoryTellsWhoWhenAndWhy() {
        Expense first = service.enter(feed("100"));
        CallerContext.set(new Caller("t1", null, "sita"));
        clock.set(Instant.parse("2026-12-27T07:00:00Z"));
        Expense second = service.correct(first.getId(), feed("90"), "Wrong bill");
        Expense third = service.correct(second.getId(), feed("80"), "Discount");

        for (Expense any : List.of(first, second, third)) {
            var history = reports.detail(any.getId()).history();
            assertThat(history).extracting(h -> h.amount().intValueExact())
                    .containsExactly(100, -100, 90, -90, 80);
            assertThat(history.get(1).reason()).isEqualTo("Wrong bill");
            assertThat(history.get(1).createdBy()).isEqualTo("sita");
            assertThat(history.get(1).createdAt()).isEqualTo(Instant.parse("2026-12-27T07:00:00Z"));
            assertThat(history.get(2).reason()).isEqualTo("Wrong bill");
            assertThat(history.get(3).reason()).isEqualTo("Discount");
        }
    }

    @Test
    void anAmountBelowWhatIsPaidIsRefusedAndChangesNothing() {
        Expense paid = paidInFull("59500");

        assertThatThrownBy(() -> service.correct(paid.getId(), feed("59000"), "x")).isInstanceOf(BusinessException.class);

        assertThat(now(paid).status()).isEqualTo(ExpenseStatus.PAID);
        assertThat(jdbc.queryForObject("select count(*) from finance.expenses", Integer.class)).isOne();
    }

    @Test
    void aPaidExpenseIsCancelledOnlyAfterItsPaymentsAreReversed() {
        Expense e = service.enter(feed("100"));
        Payment payment = service.pay(e.getId(), bank("100"));
        assertThatThrownBy(() -> service.cancel(e.getId(), "x")).isInstanceOf(BusinessException.class);

        service.reversePayment(payment.getId(), "Not ours");
        service.cancel(e.getId(), "Not ours");

        assertThat(now(e).status()).isEqualTo(ExpenseStatus.CANCELLED);
        assertThat(december().spent()).isZero();
        assertThat(december().settled()).isZero();
        assertThatThrownBy(() -> service.pay(e.getId(), bank("1"))).isInstanceOf(BusinessException.class);
    }

    @Test
    void anExpenseIsCorrectedOnceAndAReversalNever() {
        Expense wrong = service.enter(feed("100"));
        service.correct(wrong.getId(), feed("90"), "x");
        String reversalId = jdbc.queryForObject("select id from finance.expenses where reversal_of = ?", String.class,
                wrong.getId());

        for (String id : List.of(wrong.getId(), reversalId)) {
            assertThatThrownBy(() -> service.correct(id, feed("1"), "x")).isInstanceOf(BusinessException.class);
            assertThatThrownBy(() -> service.cancel(id, "x")).isInstanceOf(BusinessException.class);
            assertThatThrownBy(() -> service.pay(id, bank("1"))).isInstanceOf(BusinessException.class);
        }
    }

    @Test
    void aLeasePayRunOrBillIsCorrectedWhereItWasMade() {
        for (ExpenseSource source : List.of(ExpenseSource.LEASE, ExpenseSource.SALARY, ExpenseSource.SERVICE_BILL,
                ExpenseSource.ADVANCE)) {
            Expense made = service.post(feed("100"), source, "s1", BigDecimal.ZERO);
            assertThatThrownBy(() -> service.correct(made.getId(), feed("1"), "x")).isInstanceOf(BusinessException.class);
            assertThatThrownBy(() -> service.cancel(made.getId(), "x")).isInstanceOf(BusinessException.class);
        }
        Expense imported = service.post(feed("-7000"), ExpenseSource.IMPORT, null, BigDecimal.ZERO);
        assertThat(service.correct(imported.getId(), feed("-8000"), "x").getAmount()).isEqualByComparingTo("-8000");
    }

    @Test
    void theOwningServiceMayReplaceAndWithdraw() {
        Expense july = service.post(expense(ExpenseType.LEASE, LocalDate.of(2027, 7, 1), "500"), ExpenseSource.LEASE,
                "i2", BigDecimal.ZERO);

        Expense later = service.replace(july.getId(), expense(ExpenseType.LEASE, LocalDate.of(2027, 8, 1), "600"),
                "Agreed later");
        assertThat(later.getSource()).isEqualTo(ExpenseSource.LEASE);
        assertThat(later.getSourceId()).isEqualTo("i2");
        assertThat(december().upcoming()).isEqualByComparingTo("600");

        service.withdraw(later.getId(), "Sold");
        assertThat(december().upcoming()).isZero();
    }

    @Test
    void aRecoveredAdvanceFollowsTheReplacementAndIsTakenBackOnWithdrawal() {
        Expense salary = service.post(expense(ExpenseType.SALARY, DEC_1, "42000"), ExpenseSource.SALARY, "p1",
                new BigDecimal("5000"));
        Expense fixed = service.replace(salary.getId(), expense(ExpenseType.SALARY, DEC_1, "40000"), "No bonus");
        assertThat(now(fixed).due()).isEqualByComparingTo("35000");

        service.withdraw(fixed.getId(), "Paid elsewhere");

        assertThat(december().settled()).isZero();
        assertThat(jdbc.queryForObject("select sum(recovered_amount) from finance.expenses", BigDecimal.class)).isZero();
    }

    @Test
    void aReasonAndAValidReplacementAreNeeded() {
        Expense e = service.enter(feed("100"));

        for (String reason : new String[] {null, "", "  ", "x".repeat(501)}) {
            assertThatThrownBy(() -> service.correct(e.getId(), feed("90"), reason)).isInstanceOf(BusinessException.class);
            assertThatThrownBy(() -> service.cancel(e.getId(), reason)).isInstanceOf(BusinessException.class);
        }
        for (NewExpense wrong : List.of(feed("0"), feed("-1"), feed("1.005"),
                expense(ExpenseType.FEED, TODAY.plusDays(1), "1"))) {
            assertThatThrownBy(() -> service.correct(e.getId(), wrong, "x")).isInstanceOf(BusinessException.class);
        }
        assertThat(now(e).status()).isEqualTo(ExpenseStatus.UNPAID);
    }

    @RepeatedTest(5)
    void aPaymentRacingACorrectionIsKeptOrRefusedNeverLost() throws Exception {
        Expense e = service.enter(feed("100"));

        var results = race(() -> service.pay(e.getId(), bank("40")),
                () -> service.correct(e.getId(), feed("90"), "Wrong bill"));

        assertThat(results.get(1).succeeded()).isTrue();
        assertThat(december().spent()).isEqualByComparingTo("90");
        assertThat(december().settled()).isEqualByComparingTo(results.get(0).succeeded() ? "40" : "0");
    }

    @RepeatedTest(5)
    void ofTwoCorrectionsAtOnceOneIsRefused() throws Exception {
        Expense e = service.enter(feed("100"));

        var results = race(() -> service.correct(e.getId(), feed("90"), "a"),
                () -> service.correct(e.getId(), feed("80"), "b"));

        assertThat(results).filteredOn(r -> r.succeeded()).hasSize(1);
        assertThat(reports.entries(DEC_1, DEC_31, null)).hasSize(1);
    }

    @Test
    void aCopiedExpenseWaitingForReviewCanBeRelabelledOnce() {
        Expense copied = service.post(expense(ExpenseType.OTHER, DEC_1, "100"), ExpenseSource.IMPORT, null,
                BigDecimal.ZERO);
        assertThatThrownBy(() -> service.review(copied.getId(), ExpenseType.FEED, null))
                .isInstanceOf(BusinessException.class);
        jdbc.update("update finance.expenses set needs_review = true");

        service.review(copied.getId(), ExpenseType.FEED, "Pellets");

        assertThat(now(copied).type()).isEqualTo(ExpenseType.FEED);
        assertThat(now(copied).detail()).isEqualTo("Pellets");
        assertThat(now(copied).needsReview()).isFalse();
        assertThat(jdbc.queryForObject("select count(*) from finance.expenses", Integer.class)).isOne();
    }

    /** Old recoveries of advances are negative rows; what is still open on one must be payable too. */
    @Test
    void aNegativeExpenseCanBeSettledAgainAfterACorrection() {
        Expense copied = service.enterImported(feed("-7000"), new BigDecimal("-7000"), PaymentMethod.OTHER, null);
        Expense more = service.correct(copied.getId(), feed("-8000"), "Typo");
        assertThat(now(more).due()).isEqualByComparingTo("-1000");
        for (String wrong : new String[] {"1000", "-1000.01", "0"}) {
            assertThatThrownBy(() -> service.pay(more.getId(), bank(wrong))).as(wrong)
                    .isInstanceOf(BusinessException.class);
        }

        service.pay(more.getId(), bank("-1000"));

        assertThat(now(more).status()).isEqualTo(ExpenseStatus.PAID);
        for (var payment : reports.detail(more.getId()).payments()) {
            service.reversePayment(payment.id(), "Less");
        }
        Expense less = service.correct(more.getId(), feed("-5000"), "Less");
        service.pay(less.getId(), bank("-5000"));
        assertThat(december().due()).isEqualByComparingTo("0");
    }

    @Test
    void nothingIsDueForACancelledExpense() {
        Expense e = service.enter(feed("100"));

        service.cancel(e.getId(), "Twice");

        assertThat(now(e).due()).isEqualByComparingTo("0");
    }

    @Test
    void aCopiedExpenseKeepsItsOldLabelsWhenCorrected() {
        Expense copied = service.enterImported(feed("100"), BigDecimal.ZERO, PaymentMethod.OTHER, null);
        jdbc.update("update finance.expenses set legacy_macro = 'tavudu', legacy_category = 'phonepay', "
                + "legacy_sub_type = 'pellets'");

        ExpenseResponse fixed = now(service.correct(copied.getId(), feed("90"), "Typo"));

        assertThat(fixed.legacyMacro()).isEqualTo("tavudu");
        assertThat(fixed.legacyCategory()).isEqualTo("phonepay");
        assertThat(fixed.legacySubType()).isEqualTo("pellets");
    }

    /** The lease and pay services do several steps in one transaction. */
    @Test
    void aPaymentCanBeReversedInTheTransactionThatMadeIt() {
        Expense e = service.enter(feed("100"));

        new TransactionTemplate(transactions).executeWithoutResult(status ->
                service.reversePayment(service.pay(e.getId(), bank("100")).getId(), "Undone"));

        assertThat(now(e).status()).isEqualTo(ExpenseStatus.UNPAID);
    }
}
