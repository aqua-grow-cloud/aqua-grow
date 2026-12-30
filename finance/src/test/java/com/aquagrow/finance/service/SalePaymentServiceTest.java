package com.aquagrow.finance.service;

import com.aquagrow.finance.contract.HarvestSale;
import com.aquagrow.finance.dto.PaidSale;
import com.aquagrow.finance.exception.BusinessException;
import com.aquagrow.finance.model.PaymentMethod;
import com.aquagrow.finance.model.SalePayment;
import com.aquagrow.finance.repository.SalePaymentRepository;
import com.aquagrow.finance.security.Caller;
import com.aquagrow.finance.security.CallerContext;
import com.aquagrow.finance.security.TenantIsolationException;
import com.aquagrow.finance.service.ExpenseService.NewPayment;
import com.aquagrow.finance.support.PostgresTest;
import com.aquagrow.finance.support.Race;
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
import java.util.stream.IntStream;

import static com.aquagrow.finance.support.FakeHarvestSales.sale;
import static com.aquagrow.finance.support.Race.race;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

@PostgresTest
@Import({SalePaymentService.class, ExpenseService.class, TestClock.Config.class})
class SalePaymentServiceTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 27);
    private static final LocalDate DEC_1 = LocalDate.of(2026, 12, 1);
    private static final LocalDate DEC_2 = LocalDate.of(2026, 12, 2);
    private static final String JUST_PAID = "One of these harvests was just paid. Refresh and try again.";

    @Autowired SalePaymentService service;
    @Autowired SalePaymentRepository payments;
    @Autowired TestClock clock;
    @Autowired JdbcTemplate jdbc;

    @BeforeEach
    void start() {
        jdbc.update("delete from finance.sale_payments");
        clock.set(Instant.parse("2026-12-27T06:00:00Z"));
        signIn("t1");
    }

    @AfterEach
    void signOut() {
        CallerContext.clear();
    }

    private static void signIn(String tenantId) {
        CallerContext.set(new Caller(tenantId, null, "ravi"));
    }

    private static HarvestSale harvest(String id, String amount) {
        return sale(id, "2026-12-01", "Buyer A", amount);
    }

    private static NewPayment bank(String amount) {
        return new NewPayment(TODAY, PaymentMethod.BANK, new BigDecimal(amount));
    }

    private void refused(HarvestSale sale, String amount, String message) {
        refused(sale, bank(amount), message);
    }

    private void refused(HarvestSale sale, NewPayment payment, String message) {
        assertThatThrownBy(() -> service.pay(sale, payment)).as("%s", payment)
                .isInstanceOf(BusinessException.class).hasMessage(message);
    }

    /** With a confirmed sum of all the harvests' values, which is what they are owed when none is paid. */
    private List<SalePayment> inFull(List<HarvestSale> sales, PaymentMethod method, LocalDate date) {
        return service.payInFull(sales, method, date,
                sales.stream().map(HarvestSale::amount).reduce(BigDecimal.ONE, BigDecimal::add)
                        .subtract(BigDecimal.ONE));
    }

    private void refusedInFull(List<HarvestSale> sales, LocalDate date, String message) {
        assertThatThrownBy(() -> inFull(sales, PaymentMethod.CASH, date))
                .isInstanceOf(BusinessException.class).hasMessage(message);
    }

    @Test
    void aHarvestIsPaidInParts() {
        HarvestSale sale = harvest("h1", "500.00");

        SalePayment first = service.pay(sale, bank("300"));
        service.pay(sale, bank("200.00"));

        assertThat(first.getTenantId()).isEqualTo("t1");
        assertThat(first.getCreatedBy()).isEqualTo("ravi");
        assertThat(first.getAmount()).isEqualTo(new BigDecimal("300.00"));
        assertThat(payments.paidFor("h1")).isEqualByComparingTo("500");
        refused(sale, "1.00", "Nothing is owed for this harvest");
    }

    @Test
    void noMoreThanIsOwed() {
        HarvestSale sale = harvest("h1", "500.00");

        refused(sale, "500.01", "Only ₹500.00 is owed");
        refused(sale, "0", "The amount must be more than zero");
        refused(sale, "-1", "The amount must be more than zero");
        refused(sale, "1.005", "An amount can have at most two decimals");
        assertThat(payments.paidFor("h1")).isEqualByComparingTo("0");
    }

    @Test
    void moneyGivenBackAfterACorrection() {
        service.pay(harvest("h1", "500.00"), bank("500"));
        HarvestSale corrected = harvest("h1", "400.00");

        refused(corrected, "-101", "Only ₹100.00 can be given back");
        refused(corrected, "50", "This harvest is overpaid, so the amount must be less than zero");
        service.pay(corrected, bank("-100"));

        assertThat(payments.paidFor("h1")).isEqualByComparingTo("400");
    }

    @Test
    void aPaymentMayBeBeforeTheHarvestButNotAfterToday() {
        HarvestSale sale = harvest("h1", "500.00");

        service.pay(sale, new NewPayment(DEC_1.minusDays(20), PaymentMethod.CASH, BigDecimal.TEN));

        refused(sale, new NewPayment(TODAY.plusDays(1), PaymentMethod.CASH, BigDecimal.TEN),
                "The date cannot be after today");
        refused(sale, new NewPayment(null, PaymentMethod.CASH, BigDecimal.TEN), "A date is needed");
        refused(sale, new NewPayment(TODAY, null, BigDecimal.TEN), "A payment method is needed");
        refused(sale, new NewPayment(TODAY, PaymentMethod.CASH, null), "An amount is needed");
        assertThat(payments.paidFor("h1")).isEqualByComparingTo("10");
    }

    @RepeatedTest(5)
    void twoPaymentsAtOnce() throws Exception {
        HarvestSale sale = harvest("h1", "500.00");

        var results = race(() -> service.pay(sale, bank("500")), () -> service.pay(sale, bank("500")));

        oneSucceeds(results, "Nothing is owed for this harvest");
        assertThat(payments.paidFor("h1")).isEqualByComparingTo("500");
    }

    private static void oneSucceeds(List<Race.Result> results, String refusal) {
        assertThat(results).filteredOn(Race.Result::succeeded).hasSize(1);
        assertThat(results).filteredOn(r -> !r.succeeded()).singleElement().satisfies(
                r -> assertThat(r.error()).isInstanceOf(BusinessException.class).hasMessage(refusal));
    }

    @Test
    void payInFullSavesAllOrNone() {
        List<HarvestSale> sales = List.of(harvest("h1", "100.00"), harvest("h2", "200.00"), harvest("h3", "300.00"));
        service.pay(sales.get(1), bank("200"));

        refusedInFull(sales, TODAY, JUST_PAID);

        assertThat(payments.findAll()).hasSize(1);
    }

    @Test
    void payInFullRefusesAHarvestWithoutAValue() {
        service.pay(harvest("h2", "100.00"), bank("100"));
        String noValue = "One of these harvests has no value yet";

        refusedInFull(List.of(harvest("h1", "0.00")), TODAY, noValue);
        // Also when it was paid before the value was taken off
        refusedInFull(List.of(harvest("h2", "0.00")), TODAY, noValue);
        refusedInFull(List.of(harvest("h2", "40.00")), TODAY, JUST_PAID);

        assertThat(payments.findAll()).hasSize(1);
    }

    @Test
    void payInFullPaysWhatIsStillOwed() {
        service.pay(harvest("h1", "100.00"), bank("40"));

        List<SalePayment> paid = service.payInFull(List.of(harvest("h2", "200.00"), harvest("h1", "100.00")),
                PaymentMethod.UPI, DEC_2, new BigDecimal("260"));

        assertThat(paid).extracting(SalePayment::getHarvestId, SalePayment::getAmount, SalePayment::getDate,
                        SalePayment::getMethod)
                .containsExactlyInAnyOrder(
                        tuple("h1", new BigDecimal("60.00"), DEC_2, PaymentMethod.UPI),
                        tuple("h2", new BigDecimal("200.00"), DEC_2, PaymentMethod.UPI));
    }

    @Test
    void payInFullRecordsOnlyTheSumThatWasConfirmed() {
        List<HarvestSale> sales = List.of(harvest("h1", "300.00"), harvest("h2", "200.00"));
        String changed = "What is owed has changed. Refresh and try again.";
        BigDecimal confirmed = new BigDecimal("500.00");

        // A value corrected upwards in between
        assertThatThrownBy(() -> service.payInFull(List.of(sales.getFirst(), harvest("h2", "250.00")),
                PaymentMethod.CASH, TODAY, confirmed))
                .isInstanceOf(BusinessException.class).hasMessage(changed);
        assertThat(payments.findAll()).isEmpty();
        // A part paid in between
        service.pay(sales.getFirst(), bank("100"));
        assertThatThrownBy(() -> service.payInFull(sales, PaymentMethod.CASH, TODAY, confirmed))
                .isInstanceOf(BusinessException.class).hasMessage(changed);
        assertThat(payments.findAll()).hasSize(1);
        // Nothing left of one harvest is said first
        assertThatThrownBy(() -> service.payInFull(List.of(harvest("h1", "100.00"), sales.getLast()),
                PaymentMethod.CASH, TODAY, confirmed)).hasMessage(JUST_PAID);

        // Compared by value: 400 is 400.00
        assertThat(service.payInFull(sales, PaymentMethod.CASH, TODAY, new BigDecimal("400"))).hasSize(2);
    }

    @Test
    void payInFullUsesEachHarvestsOwnDate() {
        List<SalePayment> paid = inFull(List.of(sale("h1", "2026-12-01", "Buyer A", "100.00"),
                sale("h2", "2026-12-02", "Buyer B", "200.00")), PaymentMethod.CASH, null);

        assertThat(paid).extracting(SalePayment::getHarvestId, SalePayment::getDate)
                .containsExactlyInAnyOrder(tuple("h1", DEC_1), tuple("h2", DEC_2));

        refusedInFull(List.of(harvest("h3", "1.00"), sale("h4", null, null, "1.00")), null,
                "A harvest has no date. Choose one date for all.");
        refusedInFull(List.of(sale("h5", "2026-12-28", null, "1.00")), null, "The date cannot be after today");
        refusedInFull(List.of(harvest("h6", "1.00")), TODAY.plusDays(1), "The date cannot be after today");
        assertThatThrownBy(() -> inFull(List.of(harvest("h6", "1.00")), null, TODAY))
                .hasMessage("A payment method is needed");
        assertThat(payments.findAll()).hasSize(2);
    }

    @Test
    void atMostAHundredAtOnce() {
        List<HarvestSale> many = IntStream.range(0, 101).mapToObj(i -> harvest("h" + i, "1.00")).toList();

        refusedInFull(many, TODAY, "Choose 1 to 100 harvests");
        refusedInFull(List.of(), TODAY, "Choose 1 to 100 harvests");
        refusedInFull(List.of(harvest("h1", "1.00"), harvest("h1", "1.00")), TODAY, "A harvest is chosen twice");
        assertThat(payments.findAll()).isEmpty();
        assertThat(inFull(many.subList(0, 100), PaymentMethod.CASH, TODAY)).hasSize(100);
    }

    @RepeatedTest(5)
    void twoGroupsInOppositeOrder() throws Exception {
        HarvestSale a = harvest("a", "100.00");
        HarvestSale b = harvest("b", "200.00");

        var results = race(() -> inFull(List.of(a, b), PaymentMethod.CASH, TODAY),
                () -> inFull(List.of(b, a), PaymentMethod.BANK, TODAY));

        oneSucceeds(results, JUST_PAID);
        assertThat(payments.findAll()).hasSize(2);
    }

    @RepeatedTest(5)
    void aReversalKeepsBothEntries() {
        HarvestSale sale = harvest("h1", "100.00");
        SalePayment payment = service.pay(sale, bank("60"));

        SalePayment reversal = service.reverse(payment.getId(), "Wrong harvest");

        assertThat(reversal.getAmount()).isEqualByComparingTo("-60");
        assertThat(reversal.getDate()).isEqualTo(payment.getDate());
        assertThat(reversal.getMethod()).isEqualTo(payment.getMethod());
        assertThat(reversal.getHarvestId()).isEqualTo("h1");
        assertThat(payments.historyFor("h1")).extracting(SalePayment::getId)
                .containsExactly(payment.getId(), reversal.getId());
        assertThat(payments.historyFor("h1").getFirst().getReversedById()).isEqualTo(reversal.getId());
        assertThat(payments.historyFor("h1").getLast().getReason()).isEqualTo("Wrong harvest");
        assertThat(payments.findByReversalOfIsNullAndReversedByIdIsNull()).isEmpty();
        assertThat(payments.paidFor("h1")).isEqualByComparingTo("0");
        assertThat(payments.receivedBetween(TODAY, TODAY)).isEqualByComparingTo("0");
        assertThat(payments.paidPerHarvest()).singleElement()
                .satisfies(p -> assertThat(p.paid()).isEqualByComparingTo("0"));
        service.pay(sale, bank("100"));
    }

    @Test
    void isReversedOnlyOnce() throws Exception {
        SalePayment payment = service.pay(harvest("h1", "100.00"), bank("60"));
        assertThatThrownBy(() -> service.reverse(payment.getId(), " ")).hasMessage("A reason is needed");

        var results = race(() -> service.reverse(payment.getId(), "a"), () -> service.reverse(payment.getId(), "b"));

        oneSucceeds(results, "This payment was already reversed");
        SalePayment reversal = (SalePayment) results.stream().filter(Race.Result::succeeded).findFirst()
                .orElseThrow().value();
        assertThatThrownBy(() -> service.reverse(payment.getId(), "x")).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.reverse(reversal.getId(), "x")).isInstanceOf(BusinessException.class);
        assertThat(payments.paidFor("h1")).isEqualByComparingTo("0");
    }

    /** The reversal needs no harvest, so it works also when the farm no longer has it. */
    @Test
    void moneyGivenBackIsReversedBeforeThePaymentItCameFrom() {
        SalePayment paid = service.pay(harvest("h1", "500.00"), bank("500"));
        SalePayment givenBack = service.pay(harvest("h1", "400.00"), bank("-100"));

        assertThatThrownBy(() -> service.reverse(paid.getId(), "Wrong harvest"))
                .isInstanceOf(BusinessException.class).hasMessage("Reverse the money given back first");
        assertThat(payments.historyFor("h1")).hasSize(2).allMatch(p -> p.getReversedById() == null);
        assertThat(payments.paidFor("h1")).isEqualByComparingTo("400");

        service.reverse(givenBack.getId(), "Wrong harvest");
        service.reverse(paid.getId(), "Wrong harvest");

        assertThat(payments.paidFor("h1")).isEqualTo(new BigDecimal("0.00"));
    }

    @RepeatedTest(5)
    void aReversalAndAPaymentAtOnce() throws Exception {
        HarvestSale sale = harvest("h1", "500.00");
        SalePayment first = service.pay(sale, bank("500"));

        var results = race(() -> service.reverse(first.getId(), "Wrong harvest"),
                () -> service.pay(sale, bank("500")));

        assertThat(results.getFirst().error()).isNull();
        Race.Result second = results.getLast();
        // The payment went through only if the reversal had gone first
        if (second.succeeded()) {
            assertThat(payments.paidFor("h1")).isEqualByComparingTo("500");
            assertThat(payments.findAll()).hasSize(3);
        } else {
            assertThat(second.error()).hasMessage("Nothing is owed for this harvest");
            assertThat(payments.paidFor("h1")).isEqualByComparingTo("0");
            assertThat(payments.findAll()).hasSize(2);
        }
    }

    @Test
    void whatWasReceivedGoesByPaymentDate() {
        service.pay(harvest("h1", "100.00"), new NewPayment(DEC_1, PaymentMethod.CASH, new BigDecimal("30")));
        service.pay(harvest("h1", "100.00"), bank("20"));
        service.pay(harvest("h2", "100.00"), new NewPayment(DEC_2, PaymentMethod.CASH, new BigDecimal("5")));

        assertThat(payments.receivedBetween(DEC_1, DEC_2)).isEqualByComparingTo("35");
        assertThat(payments.receivedBetween(TODAY.plusDays(1), TODAY.plusDays(2))).isEqualByComparingTo("0");
        assertThat(payments.paidPerHarvest()).extracting(PaidSale::harvestId, PaidSale::paid)
                .containsExactlyInAnyOrder(tuple("h1", new BigDecimal("50.00")), tuple("h2", new BigDecimal("5.00")));
    }

    @Test
    void anotherCompanysPaymentIsNotFound() {
        SalePayment payment = service.pay(harvest("h1", "100.00"), bank("60"));
        signIn("t2");

        assertThatThrownBy(() -> service.reverse(payment.getId(), "x"))
                .isInstanceOf(TenantIsolationException.class).hasMessage("Not found");
        assertThat(payments.paidFor("h1")).isEqualByComparingTo("0");
        assertThat(payments.paidPerHarvest()).isEmpty();
        assertThat(payments.historyFor("h1")).isEmpty();
        assertThat(payments.findByReversalOfIsNullAndReversedByIdIsNull()).isEmpty();
        assertThat(payments.receivedBetween(TODAY, TODAY)).isEqualByComparingTo("0");
    }
}
