package com.aquagrow.warehouse.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;
import java.time.ZoneId;

/** The warehouse's clock. Its zone, {@code warehouse.time-zone}, decides which date is "today". */
@Configuration(proxyBeanMethods = false)
public class ClockConfig {

    @Bean
    Clock clock(@Value("${warehouse.time-zone}") String timeZone) {
        return Clock.system(ZoneId.of(timeZone));
    }
}
