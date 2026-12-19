package com.aquagrow.warehouse.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/** Runs the {@code @Scheduled} jobs, such as the purge of old idempotency keys. */
@Configuration
@EnableScheduling
public class SchedulingConfig {
}
