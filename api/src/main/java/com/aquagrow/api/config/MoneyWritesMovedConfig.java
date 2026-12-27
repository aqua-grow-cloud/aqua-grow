package com.aquagrow.api.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/** Once finance keeps expenses, employees and salary payments, the api only shows the ones it had. */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "finance.owns-money", havingValue = "true")
public class MoneyWritesMovedConfig implements WebMvcConfigurer {

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new MoneyWritesMovedInterceptor())
                .addPathPatterns("/api/expenditures/**", "/api/employees/**", "/api/salary-payments/**");
    }
}
