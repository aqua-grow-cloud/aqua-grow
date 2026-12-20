package com.aquagrow.api.config;

import jakarta.annotation.PostConstruct;
import org.springframework.boot.logging.LogLevel;
import org.springframework.boot.logging.LoggingSystem;
import org.springframework.context.annotation.Configuration;

import java.util.List;

/**
 * Switches off the Hibernate loggers that print the values bound to and read from SQL statements, whatever the
 * logging settings say: they would print the feed token kept in {@code feed_access_links}. Runs after Spring Boot has
 * applied the configured levels, so a {@code logging.level.*} setting cannot turn them back on.
 */
@Configuration(proxyBeanMethods = false)
public class SensitiveLoggingConfig {

    static final List<String> VALUE_LOGGERS = List.of("org.hibernate.orm.jdbc.bind", "org.hibernate.orm.jdbc.extract");

    @PostConstruct
    void silenceValueLoggers() {
        LoggingSystem loggingSystem = LoggingSystem.get(getClass().getClassLoader());
        VALUE_LOGGERS.forEach(name -> loggingSystem.setLogLevel(name, LogLevel.OFF));
    }
}
