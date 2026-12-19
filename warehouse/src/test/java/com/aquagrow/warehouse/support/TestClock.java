package com.aquagrow.warehouse.support;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;

/** A clock in the warehouse's zone that a test sets, in place of {@code ClockConfig}'s. */
public class TestClock extends Clock {

    private final ZoneId zone;

    private volatile Instant now;

    public TestClock(ZoneId zone, Instant now) {
        this.zone = zone;
        this.now = now;
    }

    public void set(Instant instant) {
        now = instant;
    }

    @Override
    public ZoneId getZone() {
        return zone;
    }

    @Override
    public Clock withZone(ZoneId other) {
        return new TestClock(other, now);
    }

    @Override
    public Instant instant() {
        return now;
    }

    @TestConfiguration(proxyBeanMethods = false)
    public static class Config {

        @Bean
        TestClock clock() {
            return new TestClock(ZoneId.of("Africa/Johannesburg"), Instant.now());
        }
    }
}
