package com.aquagrow.api.config;

import com.aquagrow.api.exception.BusinessException;
import com.aquagrow.api.warehouse.CompanyFeedStatusService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Refuses a {@link LocalFeedStockWrite} for a company that feeds from the warehouse. It runs before every other
 * interceptor, open-in-view included, because asking whether the company is switched on may call the warehouse,
 * which must not happen with a database session held. Without a warehouse URL it answers at once and refuses nothing.
 */
@Configuration(proxyBeanMethods = false)
public class LocalFeedStockGuardConfig {

    static final String REFUSAL = "Your company's feed stock, orders and suppliers are kept by the feed warehouse";

    @Bean
    public WebMvcConfigurer localFeedStockGuardConfigurer(ObjectProvider<CompanyFeedStatusService> companyStatus) {
        return new WebMvcConfigurer() {
            @Override
            public void addInterceptors(InterceptorRegistry registry) {
                registry.addInterceptor(new LocalFeedStockGuard(companyStatus)).order(Ordered.HIGHEST_PRECEDENCE);
            }
        };
    }

    static final class LocalFeedStockGuard implements HandlerInterceptor {

        private final ObjectProvider<CompanyFeedStatusService> companyStatus;

        LocalFeedStockGuard(ObjectProvider<CompanyFeedStatusService> companyStatus) {
            this.companyStatus = companyStatus;
        }

        @Override
        public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
            if (handler instanceof HandlerMethod method && method.hasMethodAnnotation(LocalFeedStockWrite.class)) {
                CompanyFeedStatusService status = companyStatus.getIfAvailable();
                if (status != null && status.isSwitchedOn()) {
                    throw new BusinessException(REFUSAL);
                }
            }
            return true;
        }
    }
}
