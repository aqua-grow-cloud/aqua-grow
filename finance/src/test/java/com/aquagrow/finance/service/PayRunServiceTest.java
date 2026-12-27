package com.aquagrow.finance.service;

import com.aquagrow.finance.dto.ExpenseResponse;
import com.aquagrow.finance.dto.PayMonthLine;
import com.aquagrow.finance.dto.PayslipResponse;
import com.aquagrow.finance.exception.BusinessException;
import com.aquagrow.finance.model.ExpenseSource;
import com.aquagrow.finance.model.ExpenseStatus;
import com.aquagrow.finance.model.ExpenseType;
import com.aquagrow.finance.model.PaymentMethod;
import com.aquagrow.finance.model.Payslip;
import com.aquagrow.finance.service.ExpenseService.NewPayment;
import com.aquagrow.finance.service.PayRunService.PayLine;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;

import static com.aquagrow.finance.support.Race.race;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PayRunServiceTest extends PayTestBase {

    private Payslip payDecember(PayLine line) {
        return pay.confirm(DEC, List.of(line), null, null, byBank(DEC_27)).getFirst();
    }

    private PayslipResponse slip(Payslip p) {
        return payReports.payslips(null, null).stream().filter(s -> s.id().equals(p.getId())).findFirst().orElseThrow();
    }

    private ExpenseResponse salary() {
        return made(ExpenseSource.SALARY).getFirst();
    }

    @Test
    void aSlipIsOneSalaryExpensePaidLessTheAdvanceRecovered() {
        String ravi = worker("Ravi");
        advances.give(ravi, money("15000"), DEC_1, PaymentMethod.CASH);
        Payslip p = payDecember(line(ravi, "40000", "2000", "5000"));

        ExpenseResponse e = salary();
        assertThat(e.type()).isEqualTo(ExpenseType.SALARY);
        assertThat(e.amount()).isEqualByComparingTo("42000");
        assertThat(e.settled()).isEqualByComparingTo("42000");
        assertThat(e.status()).isEqualTo(ExpenseStatus.PAID);
        assertThat(e.date()).isEqualTo(DEC_27);
        assertThat(e.payee()).isEqualTo("Ravi");
        assertThat(jdbc.queryForObject("select sum(amount) from finance.payments", java.math.BigDecimal.class))
                .isEqualByComparingTo("37000");
        assertThat(advances.balance(ravi)).isEqualByComparingTo("10000");
        assertThat(spent()).isEqualByComparingTo("42000");
        assertThat(slip(p)).satisfies(s -> {
            assertThat(s.base()).isEqualByComparingTo("40000");
            assertThat(s.bonus()).isEqualByComparingTo("2000");
            assertThat(s.recovered()).isEqualByComparingTo("5000");
            assertThat(s.employeeName()).isEqualTo("Ravi");
            assertThat(s.month()).isEqualTo(DEC);
        });
    }

    @Test
    void aMonthIsPaidOnce() {
        String ravi = worker("Ravi");
        payDecember(line(ravi, "40000", "0", "0"));
        assertThatThrownBy(() -> pay.confirm(DEC, List.of(line(ravi, "40000", "0", "0")), null, null, null))
                .isInstanceOf(BusinessException.class).hasMessageContaining("Ravi").hasMessageContaining("December 2026");
        pay.confirm(NOV, List.of(line(ravi, "40000", "0", "0")), null, null, null);
        assertThat(made(ExpenseSource.SALARY)).extracting(ExpenseResponse::date)
                .containsExactly(LocalDate.of(2026, 11, 30), DEC_27);
    }

    @Test
    void payStillOwedIsDueLessTheRecoveredAdvance() {
        String ravi = worker("Ravi");
        advances.give(ravi, money("5000"), DEC_1, PaymentMethod.CASH);
        pay.confirm(DEC, List.of(line(ravi, "40000", "0", "5000")), "b1", "818a", null);

        assertThat(salary().due()).isEqualByComparingTo("35000");
        assertThat(salary().batchName()).isEqualTo("818a");
        expenses.pay(salary().id(), new NewPayment(DEC_27, PaymentMethod.CASH, money("35000")));
        assertThat(salary().status()).isEqualTo(ExpenseStatus.PAID);
    }

    @Test
    void payThatOnlyRecoversAnAdvanceHandsNothingOver() {
        String ravi = worker("Ravi");
        advances.give(ravi, money("9000"), DEC_1, PaymentMethod.CASH);
        payDecember(line(ravi, "8000", "1000", "9000"));
        assertThat(salary().status()).isEqualTo(ExpenseStatus.PAID);
        assertThat(jdbc.queryForObject("select count(*) from finance.payments", Integer.class)).isZero();
    }

    @Test
    void recoveringCannotExceedTheBalanceOrThePay() {
        String ravi = worker("Ravi");
        advances.give(ravi, money("5000"), DEC_1, PaymentMethod.CASH);
        assertThatThrownBy(() -> payDecember(line(ravi, "40000", "0", "5000.01"))).hasMessageContaining("₹5000.00");
        assertThatThrownBy(() -> payDecember(line(ravi, "4000", "500", "4501"))).hasMessageContaining("Ravi");
        assertThatThrownBy(() -> payDecember(line(ravi, "0", "0", "0"))).hasMessageContaining("Ravi");
        assertThatThrownBy(() -> payDecember(line(ravi, "-1", "5", "0"))).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> payDecember(line(ravi, "5", "-1", "0"))).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> payDecember(line(ravi, "5", "0", "-1"))).isInstanceOf(BusinessException.class);
        assertThat(spent()).isEqualByComparingTo("0");
        assertThat(advances.balance(ravi)).isEqualByComparingTo("5000");
    }

    /** The old advance was an expense already, so getting it back lowers what the farm spent. */
    @Test
    void recoveringAnAdvanceFromBeforeTheSwitchoverIsNotCountedTwice() {
        String ravi = worker("Ravi");
        carriedOver(ravi, "3000");
        advances.give(ravi, money("4000"), DEC_1, PaymentMethod.CASH);
        Payslip p = payDecember(line(ravi, "40000", "0", "5000"));

        ExpenseResponse back = made(ExpenseSource.ADVANCE).getFirst();
        assertThat(back.type()).isEqualTo(ExpenseType.EMPLOYEE_ADVANCE);
        assertThat(back.amount()).isEqualByComparingTo("-3000");
        assertThat(back.status()).isEqualTo(ExpenseStatus.PAID);
        assertThat(back.date()).isEqualTo(DEC_27);
        assertThat(spent()).isEqualByComparingTo("37000");
        assertThat(reports.summary(null, null, null).due()).isEqualByComparingTo("0");

        pay.cancelPayslip(p.getId(), "Wrong");
        assertThat(spent()).isEqualByComparingTo("0");
        assertThat(advances.balance(ravi)).isEqualByComparingTo("7000");
        advances.writeOff(ravi, money("3000"), "Still the old advance first");
        assertThat(spent()).isEqualByComparingTo("0");
    }

    /** Its cost is among the copied expenses. The farm app did not know which month it was for, so that can be wrong. */
    @Test
    void aSlipCopiedFromTheFarmAppHasNoExpenseAndCanGiveItsMonthBack() {
        String ravi = worker("Ravi");
        jdbc.update("insert into finance.payslips (id, tenant_id, employee_id, month, base, bonus, recovered, created_at, "
                + "version) values ('old', 't1', ?, '2026-11-01', 40000, 0, 5000, now(), 0)", ravi);
        jdbc.update("insert into finance.work_coverage (id, tenant_id, employee_id, month, source_id, version) "
                + "values ('c', 't1', ?, '2026-11-01', 'old', 0)", ravi);
        payDecember(line(ravi, "40000", "0", "0"));

        List<PayslipResponse> slips = payReports.payslips(ravi, null);
        assertThat(slips).hasSize(2);
        assertThat(slips).filteredOn(s -> s.id().equals("old")).singleElement()
                .satisfies(s -> {
                    assertThat(s.expense()).isNull();
                    assertThat(s.coversMonth()).isTrue();
                });
        assertThatThrownBy(() -> pay.confirm(NOV, List.of(line(ravi, "40000", "0", "0")), null, null, null))
                .hasMessageContaining("already paid");

        pay.cancelPayslip("old", "Was for October");
        assertThat(payReports.payslips(ravi, NOV)).singleElement()
                .satisfies(s -> assertThat(s.coversMonth()).isFalse());
        assertThat(spent()).isEqualByComparingTo("40000");
        assertThatThrownBy(() -> pay.cancelPayslip("old", "x")).hasMessageContaining("already cancelled");
        pay.confirm(NOV, List.of(line(ravi, "40000", "0", "0")), null, null, null);
    }

    @Test
    void cancellingPutsEverythingBackAndTheMonthCanBePaidAgain() {
        String ravi = worker("Ravi");
        advances.give(ravi, money("5000"), DEC_1, PaymentMethod.CASH);
        Payslip p = payDecember(line(ravi, "40000", "0", "5000"));
        pay.cancelPayslip(p.getId(), "Bonus forgotten");

        assertThat(spent()).isEqualByComparingTo("0");
        assertThat(reports.summary(null, null, null).settled()).isEqualByComparingTo("0");
        assertThat(advances.balance(ravi)).isEqualByComparingTo("5000");
        assertThat(slip(p).expense().status()).isEqualTo(ExpenseStatus.CANCELLED);
        assertThatThrownBy(() -> pay.cancelPayslip(p.getId(), "x")).hasMessageContaining("already cancelled");

        payDecember(line(ravi, "40000", "2000", "5000"));
        assertThat(spent()).isEqualByComparingTo("42000");
        assertThat(payReports.payslips(ravi, DEC)).hasSize(2);
        assertThat(payReports.payslips(ravi, NOV)).isEmpty();
    }

    @Test
    void oneWrongLineStopsTheWholeRun() {
        String ravi = worker("Ravi");
        String sita = worker("Sita");
        payDecember(line(sita, "1", "0", "0"));
        assertThatThrownBy(() -> pay.confirm(DEC, List.of(line(ravi, "40000", "0", "0"), line(sita, "1", "0", "0")),
                null, null, null)).hasMessageContaining("Sita");
        assertThatThrownBy(() -> pay.confirm(NOV, List.of(line(ravi, "1", "0", "0"), line(ravi, "1", "0", "0")),
                null, null, null)).hasMessageContaining("twice");
        assertThatThrownBy(() -> pay.confirm(NOV, List.of(), null, null, null)).isInstanceOf(BusinessException.class);
        assertThat(spent()).isEqualByComparingTo("1");
    }

    @Test
    void onlyDirectWorkersOfAMonthThatHasBegunArePaid() {
        String ravi = worker("Ravi");
        assertThatThrownBy(() -> pay.confirm(JAN, List.of(line(ravi, "1", "0", "0")), null, null, null))
                .hasMessageContaining("January 2027");
        String meena = worker("Meena", companies.create("Sample Services", null).getId());
        assertThatThrownBy(() -> payDecember(line(meena, "1", "0", "0"))).hasMessageContaining("Sample Services");

        String kiran = employees.create(details("Kiran", DEC_1, LocalDate.of(2026, 12, 10)), null).getId();
        assertThatThrownBy(() -> pay.confirm(NOV, List.of(line(kiran, "1", "0", "0")), null, null, null))
                .hasMessageContaining("joined");
        today("2027-01-05");
        assertThatThrownBy(() -> pay.confirm(JAN, List.of(line(kiran, "1", "0", "0")), null, null, null))
                .hasMessageContaining("left");
        payDecember(line(kiran, "1", "0", "0"));
        assertThat(salary().date()).isEqualTo(LocalDate.of(2026, 12, 31));
    }

    @Test
    void theMonthListsWhoWorkedAndWhoIsPaid() {
        String ravi = worker("Ravi");
        String company = companies.create("Sample Services", null).getId();
        worker("Meena", company);
        employees.create(details("Gone", null, LocalDate.of(2026, 11, 30)), null);
        advances.give(ravi, money("10"), DEC_1, PaymentMethod.CASH);
        payDecember(line(ravi, "40000", "0", "0"));

        List<PayMonthLine> lines = payReports.month(DEC);
        assertThat(lines).extracting(PayMonthLine::name).containsExactly("Meena", "Ravi");
        assertThat(lines.getFirst().companyName()).isEqualTo("Sample Services");
        assertThat(lines.getFirst().covered()).isFalse();
        assertThat(lines.getLast().companyId()).isNull();
        assertThat(lines.getLast().covered()).isTrue();
        assertThat(lines.getLast().advanceBalance()).isEqualByComparingTo("10");
        assertThat(payReports.month(YearMonth.of(2026, 10))).hasSize(3);
    }

    @RepeatedTest(3)
    void twoPeoplePayingTheSameMonthPayOnce() throws Exception {
        String ravi = worker("Ravi");
        String sita = worker("Sita");
        var results = race(
                () -> pay.confirm(DEC, List.of(line(ravi, "1", "0", "0"), line(sita, "1", "0", "0")), null, null, null),
                () -> pay.confirm(DEC, List.of(line(sita, "1", "0", "0"), line(ravi, "1", "0", "0")), null, null, null));
        assertThat(results).filteredOn(r -> r.succeeded()).hasSize(1);
        assertThat(results).filteredOn(r -> !r.succeeded()).singleElement()
                .satisfies(r -> assertThat(r.error()).isInstanceOf(BusinessException.class));
        assertThat(spent()).isEqualByComparingTo("2");
    }

    @RepeatedTest(3)
    void cancellingWhileAnotherPaysLeavesNoMoneyBehind() throws Exception {
        String ravi = worker("Ravi");
        Payslip p = pay.confirm(DEC, List.of(line(ravi, "100", "0", "0")), null, null, null).getFirst();
        String expense = salary().id();
        race(() -> { pay.cancelPayslip(p.getId(), "x"); return null; },
                () -> expenses.pay(expense, new NewPayment(DEC_27, PaymentMethod.CASH, money("100"))));
        assertThat(slip(p).expense().status()).isEqualTo(ExpenseStatus.CANCELLED);
        assertThat(jdbc.queryForObject("select coalesce(sum(amount), 0) from finance.payments",
                java.math.BigDecimal.class)).isEqualByComparingTo("0");
    }
}
