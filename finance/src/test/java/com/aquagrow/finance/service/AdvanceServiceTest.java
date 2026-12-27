package com.aquagrow.finance.service;

import com.aquagrow.finance.dto.AdvanceResponse;
import com.aquagrow.finance.dto.ExpenseResponse;
import com.aquagrow.finance.exception.BusinessException;
import com.aquagrow.finance.model.Advance;
import com.aquagrow.finance.model.AdvanceKind;
import com.aquagrow.finance.model.ExpenseSource;
import com.aquagrow.finance.model.ExpenseStatus;
import com.aquagrow.finance.model.ExpenseType;
import com.aquagrow.finance.model.PaymentMethod;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;

import java.util.List;

import static com.aquagrow.finance.support.Race.race;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AdvanceServiceTest extends PayTestBase {

    private Advance give(String employee, String amount) {
        return advances.give(employee, money(amount), DEC_1, PaymentMethod.CASH);
    }

    private AdvanceResponse of(String employee, AdvanceKind kind) {
        return payReports.advances(employee).stream().filter(a -> a.kind() == kind).findFirst().orElseThrow();
    }

    @Test
    void anAdvanceIsMoneyToGetBackAndNotAnExpense() {
        String ravi = worker("Ravi");
        give(ravi, "15000");
        give(ravi, "500.50");

        assertThat(advances.balance(ravi)).isEqualByComparingTo("15500.50");
        assertThat(reports.entries(null, null, null)).isEmpty();
        assertThat(payReports.advances(ravi)).extracting(AdvanceResponse::method)
                .containsOnly(PaymentMethod.CASH);
    }

    @Test
    void wrongAdvancesAreRefused() {
        String ravi = worker("Ravi");
        assertThatThrownBy(() -> give(ravi, "0")).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> give(ravi, "1.005")).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> advances.give(ravi, money("1"), DEC_27.plusDays(1), PaymentMethod.CASH))
                .hasMessageContaining("after today");
        assertThatThrownBy(() -> advances.give(ravi, money("1"), DEC_1, null)).hasMessageContaining("method");
        assertThatThrownBy(() -> give("nobody", "1")).hasMessage("Not found");
        String meena = worker("Meena", companies.create("Sample Services", null).getId());
        assertThatThrownBy(() -> give(meena, "1")).hasMessageContaining("Sample Services");
    }

    @Test
    void writingOffMakesAnExpenseThatIsAlreadySettled() {
        String ravi = worker("Ravi");
        give(ravi, "15000");
        advances.writeOff(ravi, money("4000"), "Left the farm");

        assertThat(advances.balance(ravi)).isEqualByComparingTo("11000");
        ExpenseResponse e = made(ExpenseSource.ADVANCE).getFirst();
        assertThat(e.type()).isEqualTo(ExpenseType.EMPLOYEE_ADVANCE);
        assertThat(e.amount()).isEqualByComparingTo("4000");
        assertThat(e.status()).isEqualTo(ExpenseStatus.PAID);
        assertThat(e.payee()).isEqualTo("Ravi");
        assertThat(e.date()).isEqualTo(DEC_27);
        assertThatThrownBy(() -> advances.writeOff(ravi, money("11000.01"), "x")).hasMessageContaining("₹11000.00");
        assertThatThrownBy(() -> advances.writeOff(ravi, money("1"), " ")).hasMessageContaining("reason");
    }

    /** It was an expense in the farm app already. */
    @Test
    void writingOffAnAdvanceFromBeforeTheSwitchoverMakesNoExpense() {
        String ravi = worker("Ravi");
        carriedOver(ravi, "3000");
        give(ravi, "2000");
        advances.writeOff(ravi, money("3000"), "x");
        assertThat(spent()).isEqualByComparingTo("0");

        advances.writeOff(ravi, money("2000"), "x");
        assertThat(spent()).isEqualByComparingTo("2000");
        assertThat(advances.balance(ravi)).isEqualByComparingTo("0");
    }

    @Test
    void aMistakeIsTakenBack() {
        String ravi = worker("Ravi");
        Advance wrong = give(ravi, "150000");
        advances.reverse(wrong.getId(), "One zero too many");
        assertThat(advances.balance(ravi)).isEqualByComparingTo("0");
        assertThat(payReports.advances(ravi)).hasSize(2);
        assertThatThrownBy(() -> advances.reverse(wrong.getId(), "x")).hasMessageContaining("already taken back");

        give(ravi, "100");
        advances.writeOff(ravi, money("40"), "x");
        AdvanceResponse off = of(ravi, AdvanceKind.WRITTEN_OFF);
        advances.reverse(off.id(), "He is back");
        assertThat(advances.balance(ravi)).isEqualByComparingTo("100");
        assertThat(spent()).isEqualByComparingTo("0");
    }

    @Test
    void anAdvanceThatWasPartlyRecoveredCannotBeTakenBack() {
        String ravi = worker("Ravi");
        Advance given = give(ravi, "1000");
        pay.confirm(DEC, List.of(line(ravi, "500", "0", "1")), null, null, null);

        assertThatThrownBy(() -> advances.reverse(given.getId(), "x")).isInstanceOf(BusinessException.class)
                .hasMessageContaining("₹999.00");
        String recovery = of(ravi, AdvanceKind.RECOVERED).id();
        assertThatThrownBy(() -> advances.reverse(recovery, "x")).hasMessageContaining("pay slip");
    }

    private String writeOffAll(String employee) {
        advances.writeOff(employee, money("1000"), "x");
        return employee;
    }

    @RepeatedTest(3)
    void theSameBalanceIsNotWrittenOffTwice() throws Exception {
        String ravi = worker("Ravi");
        give(ravi, "1000");
        var results = race(() -> writeOffAll(ravi), () -> writeOffAll(ravi));

        assertThat(results).filteredOn(r -> r.succeeded()).hasSize(1);
        assertThat(advances.balance(ravi)).isEqualByComparingTo("0");
        assertThat(spent()).isEqualByComparingTo("1000");
    }
}
