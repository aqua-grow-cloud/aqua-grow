package com.aquagrow.finance.service;

import com.aquagrow.finance.dto.ExpenseResponse;
import com.aquagrow.finance.dto.InstalmentResponse;
import com.aquagrow.finance.dto.LeaseResponse;
import com.aquagrow.finance.dto.PaymentResponse;
import com.aquagrow.finance.exception.BusinessException;
import com.aquagrow.finance.exception.NotFoundException;
import com.aquagrow.finance.model.Expense;
import com.aquagrow.finance.model.ExpenseSource;
import com.aquagrow.finance.model.ExpenseStatus;
import com.aquagrow.finance.model.ExpenseType;
import com.aquagrow.finance.model.Lease;
import com.aquagrow.finance.model.LeaseStatus;
import com.aquagrow.finance.model.PaymentMethod;
import com.aquagrow.finance.security.Caller;
import com.aquagrow.finance.security.CallerContext;
import com.aquagrow.finance.service.ExpenseService.NewExpense;
import com.aquagrow.finance.service.ExpenseService.NewPayment;
import com.aquagrow.finance.service.LeaseService.LeaseResult;
import com.aquagrow.finance.service.LeaseService.NewInstalment;
import com.aquagrow.finance.service.LeaseService.NewLease;
import com.aquagrow.finance.service.LeaseService.PondRef;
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
import java.util.Arrays;
import java.util.List;

import static com.aquagrow.finance.support.Race.race;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

@PostgresTest
@Import({LeaseService.class, LeaseReportService.class, ExpenseService.class, ExpenseReportService.class,
        TestClock.Config.class})
class LeaseServiceTest {

    private static final LocalDate JAN_1 = LocalDate.of(2027, 1, 1);
    private static final LocalDate DEC_31 = LocalDate.of(2027, 12, 31);
    private static final PondRef POND_1 = new PondRef("p1", "Pond 1");
    private static final PondRef POND_2 = new PondRef("p2", "Pond 2");

    @Autowired LeaseService service;
    @Autowired LeaseReportService leases;
    @Autowired ExpenseService expenses;
    @Autowired ExpenseReportService reports;
    @Autowired TestClock clock;
    @Autowired JdbcTemplate jdbc;

    @BeforeEach
    void start() {
        for (String table : new String[] {"lease_instalments", "lease_ponds", "leases", "payments", "expenses"}) {
            jdbc.update("delete from finance." + table);
        }
        today("2026-12-27");
        CallerContext.set(new Caller("t1", null, "ravi"));
    }

    @AfterEach
    void signOut() {
        CallerContext.clear();
    }

    private void today(String date) {
        clock.set(Instant.parse(date + "T06:00:00Z"));
    }

    private static NewInstalment on(String date, String amount) {
        return new NewInstalment(LocalDate.parse(date), new BigDecimal(amount), null, null);
    }

    private static NewLease lease(String total, NewInstalment... instalments) {
        return lease(List.of(POND_1, POND_2), JAN_1, DEC_31, null, total, instalments);
    }

    private static NewLease lease(List<PondRef> ponds, LocalDate start, LocalDate end, String replaces, String total,
                                  NewInstalment... instalments) {
        return new NewLease("K. Rao", ponds, new BigDecimal("10.77"), new BigDecimal("110000"), new BigDecimal(total),
                start, end, Arrays.asList(instalments), replaces);
    }

    private static NewLease halves() {
        return lease("1184700", on("2027-01-01", "592350"), on("2027-07-01", "592350"));
    }

    private static NewLease halvesReplacing(String expenseId) {
        return lease(List.of(POND_1), JAN_1, DEC_31, expenseId, "1184700",
                on("2027-07-01", "592350"), on("2027-01-01", "592350"));
    }

    private LeaseResponse now(LeaseResult r) {
        return leases.detail(r.lease().getId());
    }

    private ExpenseResponse instalment(LeaseResult r, int index) {
        return now(r).instalments().get(index).expense();
    }

    /** Corrects an instalment from a page that shows it as it stands. */
    private Lease correct(String id, NewInstalment replacement, String reason) {
        String shown = jdbc.queryForObject("""
                select e.id from finance.expenses e where e.source_id = ? and e.reversal_of is null
                  and not exists (select 1 from finance.expenses r where r.replaces_id = e.id)""", String.class, id);
        return service.correctInstalment(id, shown, replacement, reason);
    }

    private void pay(ExpenseResponse expense, String amount) {
        expenses.pay(expense.id(), new NewPayment(LocalDate.now(clock), PaymentMethod.BANK, new BigDecimal(amount)));
    }

    private Expense copied(String amount, String paid) {
        return expenses.enterImported(new NewExpense(LocalDate.of(2026, 12, 20), ExpenseType.LEASE, null,
                new BigDecimal(amount), "Old lease", null, null, null), new BigDecimal(paid), PaymentMethod.UPI, "copy");
    }

    @Test
    void everyInstalmentBecomesAnUnpaidLeaseExpenseOnItsDueDate() {
        LeaseResult r = service.confirm(lease("1184700", on("2027-07-01", "592350"),
                new NewInstalment(JAN_1, new BigDecimal("592350"), "b1", "818a")));

        assertThat(r.warnings()).isEmpty();
        LeaseResponse lease = now(r);
        assertThat(lease.total()).isEqualByComparingTo("1184700");
        assertThat(lease.settled()).isEqualByComparingTo("0");
        assertThat(lease.status()).isEqualTo(LeaseStatus.UPCOMING);
        assertThat(lease.ponds()).extracting(PondRef::name).containsExactly("Pond 1", "Pond 2");
        assertThat(lease.createdBy()).isEqualTo("ravi");
        assertThat(lease.instalments()).extracting(InstalmentResponse::expense)
                .extracting(ExpenseResponse::date, ExpenseResponse::type, ExpenseResponse::source,
                        ExpenseResponse::status, ExpenseResponse::payee, ExpenseResponse::batchName)
                .containsExactly(
                        tuple(JAN_1, ExpenseType.LEASE, ExpenseSource.LEASE, ExpenseStatus.UPCOMING, "K. Rao", "818a"),
                        tuple(LocalDate.of(2027, 7, 1), ExpenseType.LEASE, ExpenseSource.LEASE,
                                ExpenseStatus.UPCOMING, "K. Rao", null));
        assertThat(reports.summary(null, null, null).spent()).isEqualByComparingTo("0");
        assertThat(reports.summary(null, null, null).upcoming()).isEqualByComparingTo("1184700");
    }

    @Test
    void instalmentsMustAddUpToTheTotalAndNothingIsKeptOfARefusedLease() {
        assertThatThrownBy(() -> service.confirm(lease("1184700", on("2027-01-01", "592350"))))
                .isInstanceOf(BusinessException.class).hasMessageContaining("add up to the total");
        assertThatThrownBy(() -> service.confirm(lease("100", on("2027-01-01", "150"), on("2027-02-01", "-50"))))
                .isInstanceOf(BusinessException.class);

        assertThat(leases.list()).isEmpty();
        assertThat(jdbc.queryForObject("select count(*) from finance.expenses", Integer.class)).isZero();
    }

    @Test
    void whatCannotBeALeaseIsRefused() {
        NewInstalment one = on("2027-01-01", "100");
        List<NewLease> wrong = List.of(
                lease(List.of(), JAN_1, DEC_31, null, "100", one),
                lease(List.of(POND_1, POND_1), JAN_1, DEC_31, null, "100", one),
                lease(List.of(POND_1), DEC_31, JAN_1, null, "100", one),
                lease(List.of(POND_1), LocalDate.of(27, 1, 1), DEC_31, null, "100", one),
                lease(List.of(POND_1), JAN_1, LocalDate.of(20271, 1, 1), null, "100", one),
                lease("100"),
                new NewLease(" ", List.of(POND_1), BigDecimal.ONE, null, new BigDecimal("100"), JAN_1, DEC_31,
                        List.of(one), null),
                new NewLease("K. Rao", List.of(POND_1), BigDecimal.ZERO, null, new BigDecimal("100"), JAN_1, DEC_31,
                        List.of(one), null));
        for (NewLease lease : wrong) {
            assertThatThrownBy(() -> service.confirm(lease)).as("%s", lease).isInstanceOf(BusinessException.class);
        }
        assertThat(leases.list()).isEmpty();
    }

    @Test
    void aPondLeasedTwiceOnTheSameDatesGivesAWarningAndNotARefusal() {
        service.confirm(halves());

        LeaseResult same = service.confirm(lease(List.of(POND_1), DEC_31, LocalDate.of(2028, 6, 30), null, "100",
                on("2027-12-31", "100")));
        LeaseResult after = service.confirm(lease(List.of(POND_2), LocalDate.of(2028, 1, 1),
                LocalDate.of(2028, 6, 30), null, "100", on("2028-01-01", "100")));

        assertThat(same.warnings()).singleElement().asString()
                .isEqualTo("Pond 1 is also leased from K. Rao from 1 Jan 2027 to 31 Dec 2027");
        assertThat(after.warnings()).isEmpty();
        assertThat(leases.list()).hasSize(3);
    }

    @Test
    void aLeaseEndedEarlyNoLongerClashesAfterItsNewEnd() {
        LeaseResult r = service.confirm(halves());
        today("2027-02-01");
        service.endEarly(r.lease().getId(), LocalDate.of(2027, 3, 31), "Sold");

        assertThat(service.confirm(lease(List.of(POND_1), LocalDate.of(2027, 4, 1), DEC_31, null, "100",
                on("2027-04-01", "100"))).warnings()).isEmpty();
    }

    @Test
    void anInstalmentDueOutsideTheLeaseGivesAWarning() {
        assertThat(service.confirm(lease("100", on("2072-01-01", "100"))).warnings())
                .singleElement().asString().contains("1 Jan 2072");
    }

    @Test
    void endingEarlyCancelsUnpaidFutureInstalmentsOnly() {
        LeaseResult r = service.confirm(halves());
        today("2027-02-01");

        service.endEarly(r.lease().getId(), LocalDate.of(2027, 3, 31), "Sold");

        LeaseResponse lease = now(r);
        assertThat(lease.instalments()).extracting(i -> i.expense().status())
                .containsExactly(ExpenseStatus.UNPAID, ExpenseStatus.CANCELLED);
        assertThat(lease.total()).isEqualByComparingTo("592350");
        assertThat(lease.due()).isEqualByComparingTo("592350");
        assertThat(lease.end()).isEqualTo(LocalDate.of(2027, 3, 31));
        assertThat(lease.endReason()).isEqualTo("Sold");
        assertThat(lease.status()).isEqualTo(LeaseStatus.RUNNING);
        today("2027-04-01");
        assertThat(now(r).status()).isEqualTo(LeaseStatus.ENDED);
    }

    @Test
    void anInstalmentDueWhileTheLeaseStillRunsStays() {
        LeaseResult r = service.confirm(lease("300", on("2027-01-01", "100"), on("2027-07-01", "100"),
                on("2027-10-01", "100")));
        today("2027-02-01");

        service.endEarly(r.lease().getId(), LocalDate.of(2027, 9, 30), "Sold");

        assertThat(now(r).instalments()).extracting(i -> i.expense().status())
                .containsExactly(ExpenseStatus.UNPAID, ExpenseStatus.UPCOMING, ExpenseStatus.CANCELLED);
    }

    /** Money already owed is not dropped because the end is entered late. */
    @Test
    void anInstalmentThatFellDueStaysWhenTheEndIsEnteredLate() {
        LeaseResult r = service.confirm(halves());
        today("2027-08-01");

        service.endEarly(r.lease().getId(), LocalDate.of(2027, 3, 31), "Sold");

        assertThat(now(r).instalments()).extracting(i -> i.expense().status())
                .containsExactly(ExpenseStatus.UNPAID, ExpenseStatus.UNPAID);
    }

    @Test
    void endingEarlyKeepsAPaidFutureInstalmentAndStopsAtAPartlyPaidOne() {
        LeaseResult r = service.confirm(lease("300", on("2027-01-01", "100"), on("2027-05-01", "100"),
                on("2027-07-01", "100")));
        today("2027-02-01");
        pay(instalment(r, 1), "100");
        pay(instalment(r, 2), "40");

        assertThatThrownBy(() -> service.endEarly(r.lease().getId(), LocalDate.of(2027, 3, 31), "Sold"))
                .isInstanceOf(BusinessException.class).hasMessageContaining("1 Jul 2027")
                .hasMessageContaining("everse");
        assertThat(now(r).end()).isEqualTo(DEC_31);

        expenses.reversePayment(reports.detail(instalment(r, 2).id()).payments().getFirst().id(), "x");
        service.endEarly(r.lease().getId(), LocalDate.of(2027, 3, 31), "Sold");
        assertThat(now(r).instalments()).extracting(i -> i.expense().status())
                .containsExactly(ExpenseStatus.UNPAID, ExpenseStatus.PAID, ExpenseStatus.CANCELLED);
    }

    @Test
    void aLeaseCanOnlyEndEarlierThanItDoes() {
        String id = service.confirm(halves()).lease().getId();

        for (LocalDate end : new LocalDate[] {DEC_31, LocalDate.of(2028, 1, 1), LocalDate.of(2026, 12, 31), null}) {
            assertThatThrownBy(() -> service.endEarly(id, end, "x")).as("%s", end)
                    .isInstanceOf(BusinessException.class);
        }
        assertThatThrownBy(() -> service.endEarly(id, LocalDate.of(2027, 3, 31), " "))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void aCorrectedInstalmentKeepsItsPaymentsAndChangesTheTotal() {
        LeaseResult r = service.confirm(halves());
        pay(instalment(r, 0), "200000");
        String id = now(r).instalments().getFirst().id();

        correct(id, on("2027-01-15", "500000"), "Agreed less");

        LeaseResponse lease = now(r);
        assertThat(lease.total()).isEqualByComparingTo("1092350");
        assertThat(lease.settled()).isEqualByComparingTo("200000");
        assertThat(lease.instalments()).hasSize(2);
        assertThat(lease.instalments().getFirst().id()).isEqualTo(id);
        assertThat(lease.instalments().getFirst().expense())
                .extracting(ExpenseResponse::date, ExpenseResponse::payee)
                .containsExactly(LocalDate.of(2027, 1, 15), "K. Rao");
        assertThatThrownBy(() -> correct(id, on("2027-01-15", "199999"), "x"))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> correct(id, on("2027-01-15", "-1"), "x"))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> correct(id, on("2027-01-15", "500000"), null))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void anInstalmentThatIsNotOwedCanBeSetToNothingButACancelledOneStaysCancelled() {
        LeaseResult r = service.confirm(halves());
        today("2027-02-01");
        service.endEarly(r.lease().getId(), LocalDate.of(2027, 1, 1), "Fell through");
        List<InstalmentResponse> instalments = now(r).instalments();

        correct(instalments.getFirst().id(), on("2027-01-01", "0"), "Not owed");

        assertThat(now(r).total()).isEqualByComparingTo("0");
        assertThatThrownBy(() -> correct(instalments.getLast().id(), on("2027-07-01", "5"), "x"))
                .isInstanceOf(BusinessException.class).hasMessageContaining("cancelled");
    }

    /** Someone who opened the instalment before another corrected it must not put the old amount back. */
    @Test
    void aCorrectionFromAnOldPageIsRefused() {
        LeaseResult r = service.confirm(halves());
        InstalmentResponse shown = now(r).instalments().getFirst();
        service.correctInstalment(shown.id(), shown.expense().id(), on("2027-01-01", "500000"), "Agreed less");

        assertThatThrownBy(() -> service.correctInstalment(shown.id(), shown.expense().id(),
                on("2027-01-15", "592350"), "Later")).isInstanceOf(BusinessException.class)
                .hasMessageContaining("changed");
        assertThat(now(r).total()).isEqualByComparingTo("1092350");
    }

    @Test
    void aDueDateThatCannotBeRightIsRefused() {
        LocalDate far = LocalDate.of(20271, 7, 1);
        NewInstalment wrong = new NewInstalment(far, new BigDecimal("592350"), null, null);
        assertThatThrownBy(() -> service.confirm(lease("592350", wrong))).isInstanceOf(BusinessException.class)
                .hasMessageContaining("20271");

        LeaseResult r = service.confirm(halves());
        assertThatThrownBy(() -> correct(now(r).instalments().getFirst().id(), wrong, "x"))
                .isInstanceOf(BusinessException.class).hasMessageContaining("20271");
    }

    @Test
    void severalCorrectionsAndAnEarlyEndLeaveOneRowForEachInstalment() {
        LeaseResult r = service.confirm(halves());
        String july = now(r).instalments().getLast().id();
        correct(july, on("2027-07-01", "0"), "x");
        correct(july, on("2027-07-02", "70.55"), "x");
        service.endEarly(r.lease().getId(), LocalDate.of(2027, 3, 31), "Sold");

        LeaseResponse lease = now(r);
        assertThat(lease.instalments()).extracting(i -> i.expense().status())
                .containsExactly(ExpenseStatus.UPCOMING, ExpenseStatus.CANCELLED);
        assertThat(lease.total()).isEqualByComparingTo(reports.summary(null, null, null).upcoming());
    }

    @Test
    void aLeaseEndedEarlySaysWhoEndedIt() {
        LeaseResult r = service.confirm(halves());
        CallerContext.set(new Caller("t1", null, "sita"));
        service.endEarly(r.lease().getId(), LocalDate.of(2027, 3, 31), "Sold");

        assertThat(now(r).endedBy()).isEqualTo("sita");
        assertThat(jdbc.queryForObject("select ended_at from finance.leases", java.sql.Timestamp.class).toInstant())
                .isEqualTo(clock.instant());
    }

    /** The batch's profit would rise for no reason. */
    @Test
    void replacingAnExpenseOfABatchWarnsWhenNoInstalmentBelongsToIt() {
        NewInstalment[] whole = {on("2027-01-01", "200")};
        NewInstalment[] tagged = {new NewInstalment(JAN_1, new BigDecimal("200"), "b1", "818a")};
        for (NewInstalment[] instalments : List.of(whole, tagged)) {
            Expense old = expenses.enterImported(new NewExpense(LocalDate.of(2026, 12, 20), ExpenseType.LEASE, null,
                    new BigDecimal("200"), null, null, "b1", "818a"), BigDecimal.ZERO, PaymentMethod.UPI, "copy");
            List<String> warnings = service.confirm(lease(List.of(instalments == whole ? POND_1 : POND_2), JAN_1,
                    DEC_31, old.getId(), "200", instalments)).warnings();
            if (instalments == whole) {
                assertThat(warnings).singleElement().asString().contains("818a");
            } else {
                assertThat(warnings).isEmpty();
            }
        }
    }

    @Test
    void aCopiedPaidLeaseIsReplacedByItsInstalmentsAndCountedOnce() {
        Expense old = copied("1184700", "1184700");
        today("2027-08-01");

        LeaseResult r = service.confirm(halvesReplacing(old.getId()));

        assertThat(r.warnings()).isEmpty();
        assertThat(reports.detail(old.getId()).expense().status()).isEqualTo(ExpenseStatus.CANCELLED);
        assertThat(now(r).instalments()).extracting(i -> i.expense().status())
                .containsExactly(ExpenseStatus.PAID, ExpenseStatus.PAID);
        assertThat(reports.summary(null, null, null).spent()).isEqualByComparingTo("1184700");
        assertThat(reports.summary(null, null, null).settled()).isEqualByComparingTo("1184700");
        assertThatThrownBy(() -> service.confirm(halvesReplacing(old.getId())))
                .isInstanceOf(BusinessException.class);
        assertThat(leases.list()).hasSize(1);
    }

    /** The oldest instalment is settled first, with the dates and methods the money was really paid by. */
    @Test
    void whatWasPaidIsCarriedOntoTheOldestInstalmentsFirst() {
        Expense old = copied("1184700", "500000");
        expenses.pay(old.getId(), new NewPayment(LocalDate.of(2026, 12, 25), PaymentMethod.CASH,
                new BigDecimal("200000")));

        LeaseResult r = service.confirm(halvesReplacing(old.getId()));

        assertThat(now(r).instalments()).extracting(i -> i.expense().settled())
                .containsExactly(new BigDecimal("592350.00"), new BigDecimal("107650.00"));
        assertThat(reports.detail(instalment(r, 0).id()).payments())
                .extracting(PaymentResponse::date, PaymentResponse::method, PaymentResponse::amount)
                .containsExactlyInAnyOrder(
                        tuple(LocalDate.of(2026, 12, 20), PaymentMethod.UPI, new BigDecimal("500000.00")),
                        tuple(LocalDate.of(2026, 12, 25), PaymentMethod.CASH, new BigDecimal("92350.00")));
    }

    @Test
    void onlyACopiedLeaseExpenseCanBeReplaced() {
        Expense typed = expenses.enter(new NewExpense(LocalDate.of(2026, 12, 1), ExpenseType.LEASE, null,
                new BigDecimal("1184700"), null, null, null, null));
        Expense feed = expenses.enterImported(new NewExpense(LocalDate.of(2026, 12, 1), ExpenseType.FEED, null,
                new BigDecimal("1184700"), null, null, null, null), BigDecimal.ZERO, PaymentMethod.CASH, "copy");
        Expense paidMore = copied("2000000", "2000000");

        for (Expense wrong : List.of(typed, feed, paidMore)) {
            assertThatThrownBy(() -> service.confirm(halvesReplacing(wrong.getId())))
                    .isInstanceOf(BusinessException.class);
            assertThat(reports.detail(wrong.getId()).expense().status()).isNotEqualTo(ExpenseStatus.CANCELLED);
        }
        assertThatThrownBy(() -> service.confirm(halvesReplacing("nowhere"))).isInstanceOf(NotFoundException.class);
        assertThat(leases.list()).isEmpty();
    }

    @Test
    void replacingAnExpenseOfAnotherAmountGivesAWarning() {
        assertThat(service.confirm(halvesReplacing(copied("1000000", "0").getId())).warnings())
                .singleElement().asString().contains("1000000.00");
    }

    @RepeatedTest(5)
    void twoPeopleReplacingTheSameExpenseMakeOneLease() throws Exception {
        String old = copied("1184700", "0").getId();

        assertThat(race(() -> service.confirm(halvesReplacing(old)), () -> service.confirm(halvesReplacing(old))))
                .filteredOn(result -> result.succeeded()).hasSize(1);
        assertThat(leases.list()).hasSize(1);
        assertThat(reports.summary(null, null, null).upcoming()).isEqualByComparingTo("1184700");
    }

    /** Paying and ending at once: the instalment is either paid and kept, or cancelled and unpaid. */
    @RepeatedTest(5)
    void anInstalmentIsNeverBothCancelledAndPaid() throws Exception {
        LeaseResult r = service.confirm(halves());
        ExpenseResponse july = instalment(r, 1);

        race(() -> {
            pay(july, "592350");
            return null;
        }, () -> service.endEarly(r.lease().getId(), LocalDate.of(2027, 3, 31), "Sold"));

        ExpenseResponse after = instalment(r, 1);
        assertThat(after.settled().signum() != 0 && after.status() == ExpenseStatus.CANCELLED).isFalse();
    }

    @Test
    void anotherFarmSeesAndChangesNothing() {
        LeaseResult r = service.confirm(halves());
        String instalment = now(r).instalments().getFirst().id();
        CallerContext.set(new Caller("t2", null, "mallory"));

        assertThat(leases.list()).isEmpty();
        assertThatThrownBy(() -> now(r)).isInstanceOf(RuntimeException.class);
        assertThatThrownBy(() -> service.endEarly(r.lease().getId(), LocalDate.of(2027, 3, 31), "x"))
                .isInstanceOf(RuntimeException.class);
        assertThatThrownBy(() -> correct(instalment, on("2027-01-01", "1"), "x"))
                .isInstanceOf(RuntimeException.class);
        assertThat(service.confirm(halves()).warnings()).isEmpty();
    }
}
