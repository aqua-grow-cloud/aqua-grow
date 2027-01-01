package com.aquagrow.api.service;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;

/** Today on the farm. The server's own clock runs in UTC, where an Indian morning is still yesterday. */
final class FarmDay {

    private static final ZoneId INDIA = ZoneId.of("Asia/Kolkata");

    private FarmDay() {
    }

    static LocalDate today() {
        return today(Clock.systemUTC());
    }

    static LocalDate today(Clock clock) {
        return LocalDate.now(clock.withZone(INDIA));
    }
}
