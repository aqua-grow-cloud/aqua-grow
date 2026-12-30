package com.aquagrow.finance.model;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

class SaleStatusTest {

    @ParameterizedTest
    @CsvSource({"500,0,UNPAID", "500,1,PART_PAID", "500,500,PAID", "400,500,OVERPAID", "0,0,PAID",
            "500.00,500,PAID", "0.00,1,OVERPAID"})
    void followsFromWhatIsPaid(BigDecimal amount, BigDecimal paid, SaleStatus expected) {
        assertThat(SaleStatus.of(amount, paid)).isEqualTo(expected);
    }
}
