package com.aquagrow.finance.service;

import com.aquagrow.finance.model.PaymentMethod;
import com.aquagrow.finance.model.SalePayment;
import com.aquagrow.finance.security.Caller;
import com.aquagrow.finance.security.CallerContext;
import com.aquagrow.finance.service.ExpenseService.NewPayment;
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

import static com.aquagrow.finance.support.FakeHarvestSales.sale;
import static org.assertj.core.api.Assertions.assertThat;

/** The farm asks on its own thread, so no caller of finance's is bound while it does. */
@PostgresTest
@Import({StandingHarvestPayments.class, SalePaymentService.class, ExpenseService.class, TestClock.Config.class})
class StandingHarvestPaymentsTest {

    @Autowired StandingHarvestPayments standing;
    @Autowired SalePaymentService service;
    @Autowired TestClock clock;
    @Autowired JdbcTemplate jdbc;

    @BeforeEach
    void start() {
        jdbc.update("delete from finance.sale_payments");
        clock.set(Instant.parse("2026-12-27T06:00:00Z"));
    }

    @AfterEach
    void signOut() {
        CallerContext.clear();
    }

    private SalePayment pay(String amount) {
        CallerContext.set(new Caller("t1", null, "ravi"));
        SalePayment payment = service.pay(sale("h1", "2026-12-01", "Buyer A", "500.00"),
                new NewPayment(LocalDate.of(2026, 12, 27), PaymentMethod.BANK, new BigDecimal(amount)));
        CallerContext.clear();
        return payment;
    }

    private void reverse(SalePayment payment) {
        CallerContext.set(new Caller("t1", null, "ravi"));
        service.reverse(payment.getId(), "Entered by mistake");
        CallerContext.clear();
    }

    @Test
    void aPaymentStandsUntilItIsReversed() {
        assertThat(standing.exist("t1", "h1")).isFalse();
        SalePayment first = pay("200.00");
        SalePayment second = pay("100.00");

        assertThat(standing.exist("t1", "h1")).isTrue();
        reverse(first);
        assertThat(standing.exist("t1", "h1")).isTrue();
        reverse(second);
        assertThat(standing.exist("t1", "h1")).isFalse();
    }

    @Test
    void onlyTheNamedCompanysPaymentsCount() {
        pay("200.00");

        assertThat(standing.exist("t2", "h1")).isFalse();
        assertThat(standing.exist("t1", "h2")).isFalse();
    }
}
