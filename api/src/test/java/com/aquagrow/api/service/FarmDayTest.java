package com.aquagrow.api.service;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;

/** The server's clock runs in UTC; the farm's day begins at midnight in India. */
class FarmDayTest {

    @Test
    void changesAtMidnightInIndia() {
        assertThat(FarmDay.today(at("2026-12-31T18:29:59Z"))).isEqualTo(LocalDate.of(2026, 12, 31));
        assertThat(FarmDay.today(at("2026-12-31T18:30:00Z"))).isEqualTo(LocalDate.of(2027, 1, 1));
    }

    private static Clock at(String instant) {
        return Clock.fixed(Instant.parse(instant), ZoneOffset.UTC);
    }
}
