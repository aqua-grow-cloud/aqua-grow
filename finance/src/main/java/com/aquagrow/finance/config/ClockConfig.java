package com.aquagrow.finance.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;
import java.time.ZoneId;

/** Finance's clock. Its zone, {@code finance.time-zone}, decides which date is "today". */
@Configuration(proxyBeanMethods = false)
public class ClockConfig {

    @Bean
    Clock clock(@Value("${finance.time-zone}") String timeZone) {
        return Clock.system(ZoneId.of(timeZone));
    }
}
