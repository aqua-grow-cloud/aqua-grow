package com.aquagrow.finance.service;

import com.aquagrow.finance.dto.BillLineResponse;
import com.aquagrow.finance.dto.ExpenseResponse;
import com.aquagrow.finance.dto.PayMonthLine;
import com.aquagrow.finance.dto.ServiceBillResponse;
import com.aquagrow.finance.exception.BusinessException;
import com.aquagrow.finance.model.ExpenseSource;
import com.aquagrow.finance.model.ExpenseStatus;
import com.aquagrow.finance.model.ExpenseType;
import com.aquagrow.finance.model.PaymentMethod;
import com.aquagrow.finance.model.ServiceBill;
import com.aquagrow.finance.service.ExpenseService.NewPayment;
import com.aquagrow.finance.service.ServiceBillService.BillLine;
import com.aquagrow.finance.service.ServiceBillService.NewBill;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;

import static com.aquagrow.finance.support.Race.race;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ServiceBillServiceTest extends PayTestBase {

    private String company;
    private String anil;
    private String bala;
    private String chitra;

    @BeforeEach
    void hire() {
        company = companies.create("Sample Services", null).getId();
        anil = worker("Anil", company);
        bala = worker("Bala", company);
        chitra = worker("Chitra", company);
    }

    private static BillLine of(String employeeId, String amount) {
        return new BillLine(employeeId, money(amount));
    }

    private static NewPayment paid(String amount) {
        return new NewPayment(DEC_27, PaymentMethod.BANK, money(amount));
    }

    private NewBill bill(YearMonth month, NewPayment paid, String fee, BillLine... lines) {
        return new NewBill(company, month, List.of(lines), fee == null ? null : money(fee), null, null, paid);
    }

    private NewBill december(NewPayment paid) {
        return bill(DEC, paid, "5000", of(anil, "25000"), of(bala, "18000"), of(chitra, "17000"));
    }

    private ServiceBillResponse now(ServiceBill bill) {
        return billReports.detail(bill.getId());
    }

    private ServiceBill correct(ServiceBill bill, NewBill replacement) {
        return bills.correct(bill.getId(), now(bill).expense().id(), replacement, "Wrong");
    }

    @Test
    void aBillIsOneExpenseForAllItsWorkersAndTheFee() {
        ServiceBill made = bills.confirm(december(paid("25000")));

        assertThat(reports.entries(null, null, null)).singleElement().satisfies(e -> {
            assertThat(e.type()).isEqualTo(ExpenseType.SERVICE_COMPANY);
            assertThat(e.source()).isEqualTo(ExpenseSource.SERVICE_BILL);
            assertThat(e.amount()).isEqualByComparingTo("65000");
            assertThat(e.due()).isEqualByComparingTo("40000");
            assertThat(e.payee()).isEqualTo("Sample Services");
            assertThat(e.date()).isEqualTo(DEC_27);
        });
        ServiceBillResponse bill = now(made);
        assertThat(bill.fee()).isEqualByComparingTo("5000");
        assertThat(bill.lines()).extracting(BillLineResponse::employeeName).containsExactly("Anil", "Bala", "Chitra");
        assertThat(payReports.month(DEC)).allMatch(PayMonthLine::covered);
        assertThat(billReports.list()).hasSize(1);
    }

    @Test
    void aBillStillOwedNeedsNoPaymentOrFee() {
        ServiceBill made = bills.confirm(bill(NOV, null, null, of(anil, "25000")));
        assertThat(now(made).expense().date()).isEqualTo(LocalDate.of(2026, 11, 30));
        assertThat(now(made).expense().due()).isEqualByComparingTo("25000");
        assertThat(now(made).fee()).isEqualByComparingTo("0");
    }

    @Test
    void aWorkersMonthIsPaidOnceWhetherByABillOrDirectly() {
        bills.confirm(bill(DEC, null, null, of(anil, "25000")));
        assertThatThrownBy(() -> bills.confirm(december(null))).isInstanceOf(BusinessException.class)
                .hasMessageContaining("Anil").hasMessageContaining("December 2026");
        // Another worker of the same company can still come on a second bill
        bills.confirm(bill(DEC, null, null, of(bala, "18000")));
        assertThat(spent()).isEqualByComparingTo("43000");
    }

    @Test
    void aWorkerChangesFromDirectToTheCompanyFromAMonth() {
        String ravi = worker("Ravi");
        employees.arrange(ravi, JAN, company);
        today("2027-01-31");

        assertThatThrownBy(() -> bills.confirm(bill(DEC, null, null, of(ravi, "1")))).hasMessageContaining("Ravi");
        pay.confirm(DEC, List.of(line(ravi, "40000", "0", "0")), null, null, null);
        assertThatThrownBy(() -> pay.confirm(JAN, List.of(line(ravi, "1", "0", "0")), null, null, null))
                .hasMessageContaining("Sample Services");
        bills.confirm(bill(JAN, null, null, of(ravi, "40000")));
        assertThat(spent()).isEqualByComparingTo("80000");
    }

    @Test
    void wrongBillsAreRefused() {
        String other = companies.create("Other", null).getId();
        String dev = worker("Dev", other);
        assertThatThrownBy(() -> bills.confirm(bill(DEC, null, null, of(dev, "1")))).hasMessageContaining("Dev");
        assertThatThrownBy(() -> bills.confirm(bill(DEC, null, null))).hasMessageContaining("at least one");
        assertThatThrownBy(() -> bills.confirm(bill(DEC, null, null, of(anil, "0")))).hasMessageContaining("zero");
        assertThatThrownBy(() -> bills.confirm(bill(DEC, null, "-1", of(anil, "1")))).hasMessageContaining("zero");
        assertThatThrownBy(() -> bills.confirm(bill(DEC, null, null, of(anil, "1"), of(anil, "1"))))
                .hasMessageContaining("twice");
        assertThatThrownBy(() -> bills.confirm(bill(JAN, null, null, of(anil, "1")))).hasMessageContaining("begun");
        assertThatThrownBy(() -> bills.confirm(bill(DEC, paid("2"), null, of(anil, "1")))).hasMessageContaining("due");
        assertThat(spent()).isEqualByComparingTo("0");
        assertThat(payReports.month(DEC)).noneMatch(PayMonthLine::covered);
    }

    @Test
    void correctingKeepsThePaymentAndFreesAWorkerWhoIsTakenOff() {
        ServiceBill made = bills.confirm(december(paid("25000")));
        correct(made, bill(DEC, null, "4000", of(anil, "25000"), of(bala, "19000")));

        ServiceBillResponse bill = now(made);
        assertThat(bill.expense().amount()).isEqualByComparingTo("48000");
        assertThat(bill.expense().due()).isEqualByComparingTo("23000");
        assertThat(bill.fee()).isEqualByComparingTo("4000");
        assertThat(bill.lines()).extracting(BillLineResponse::employeeName).containsExactly("Anil", "Bala");
        bills.confirm(bill(DEC, null, null, of(chitra, "17000")));
        assertThat(spent()).isEqualByComparingTo("65000");
        assertThatThrownBy(() -> correct(made, december(null))).hasMessageContaining("Chitra");
        assertThatThrownBy(() -> correct(made, bill(DEC, null, null, of(anil, "24999"))))
                .hasMessageContaining("already settled");
        assertThat(now(made).expense().amount()).isEqualByComparingTo("48000");
    }

    @Test
    void theMonthCanBeCorrectedButNotTheCompany() {
        ServiceBill made = bills.confirm(december(null));
        correct(made, bill(NOV, null, null, of(anil, "25000")));
        assertThat(now(made).month()).isEqualTo(NOV);
        assertThat(now(made).expense().date()).isEqualTo(LocalDate.of(2026, 11, 30));
        assertThat(payReports.month(DEC)).noneMatch(PayMonthLine::covered);

        company = companies.create("Other", null).getId();
        assertThatThrownBy(() -> correct(made, bill(NOV, null, null, of(anil, "1")))).hasMessageContaining("company");
    }

    /** The date a cost belongs to must not move to the day someone corrects an amount. */
    @Test
    void correctingTheAmountLaterKeepsTheDate() {
        ServiceBill made = bills.confirm(december(null));
        today("2027-02-10");
        correct(made, bill(DEC, null, null, of(anil, "1")));
        assertThat(now(made).expense().date()).isEqualTo(DEC_27);
    }

    @Test
    void aCorrectionFromAnOldPageIsRefused() {
        ServiceBill made = bills.confirm(december(null));
        String shown = now(made).expense().id();
        correct(made, bill(DEC, null, null, of(anil, "25000")));
        assertThatThrownBy(() -> bills.correct(made.getId(), shown, december(null), "x"))
                .hasMessageContaining("changed meanwhile");
    }

    @Test
    void anUnpaidBillIsCancelledAndItsWorkersCanBeBilledAgain() {
        ServiceBill made = bills.confirm(december(paid("25000")));
        assertThatThrownBy(() -> bills.cancel(made.getId(), "x")).hasMessageContaining("payments");

        String payment = jdbc.queryForObject("select id from finance.payments", String.class);
        expenses.reversePayment(payment, "x");
        bills.cancel(made.getId(), "Entered twice");
        assertThat(now(made).expense().status()).isEqualTo(ExpenseStatus.CANCELLED);
        assertThat(now(made).lines()).hasSize(3);
        assertThat(now(made).fee()).isEqualByComparingTo("5000");
        assertThatThrownBy(() -> bills.cancel(made.getId(), "x")).hasMessageContaining("already cancelled");
        assertThatThrownBy(() -> correct(made, december(null))).hasMessageContaining("cancelled");
        bills.confirm(december(null));
        assertThat(spent()).isEqualByComparingTo("65000");
    }

    @RepeatedTest(3)
    void twoPeopleEnteringTheSameBillEnterItOnce() throws Exception {
        var results = race(() -> bills.confirm(december(null)),
                () -> bills.confirm(bill(DEC, null, null, of(chitra, "1"), of(anil, "1"))));
        assertThat(results).filteredOn(r -> r.succeeded()).hasSize(1);
        assertThat(results).filteredOn(r -> !r.succeeded()).singleElement()
                .satisfies(r -> assertThat(r.error()).isInstanceOf(BusinessException.class));
        assertThat(made(ExpenseSource.SERVICE_BILL)).extracting(ExpenseResponse::amount).hasSize(1);
    }

    @RepeatedTest(3)
    void correctingAndCancellingAtOnceNeverLeavesAWorkerCoveredByNothing() throws Exception {
        ServiceBill made = bills.confirm(december(null));
        String shown = now(made).expense().id();
        race(() -> bills.correct(made.getId(), shown, bill(DEC, null, null, of(anil, "1")), "x"),
                () -> { bills.cancel(made.getId(), "x"); return null; });
        assertThat(now(made).expense().status()).isEqualTo(ExpenseStatus.CANCELLED);
        assertThat(payReports.month(DEC)).noneMatch(PayMonthLine::covered);
        assertThat(spent()).isEqualByComparingTo("0");
    }
}
