package com.aquagrow.api.config;

import com.aquagrow.api.warehouse.WarehousePaths;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.orm.jpa.support.OpenEntityManagerInViewInterceptor;
import org.springframework.web.servlet.AsyncHandlerInterceptor;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import org.springframework.web.servlet.handler.WebRequestHandlerInterceptorAdapter;

/**
 * Open-in-view as Spring Boot registers it, for every request except those that call the feed warehouse
 * ({@link WarehousePaths}, which names some paths for every method and the feed log writes by method). Declaring the
 * interceptor here makes Boot's own registration back off.
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnBooleanProperty(name = "spring.jpa.open-in-view", matchIfMissing = true)
public class OpenSessionConfig {

    @Bean
    public OpenEntityManagerInViewInterceptor openEntityManagerInViewInterceptor() {
        return new OpenEntityManagerInViewInterceptor();
    }

    @Bean
    public WebMvcConfigurer openEntityManagerInViewInterceptorConfigurer(
            OpenEntityManagerInViewInterceptor interceptor) {
        return new WebMvcConfigurer() {
            @Override
            public void addInterceptors(InterceptorRegistry registry) {
                registry.addInterceptor(
                        new ExceptWarehouseRequests(new WebRequestHandlerInterceptorAdapter(interceptor)));
            }
        };
    }

    /** Opens and closes the session for every request that {@link WarehousePaths} does not name. */
    static final class ExceptWarehouseRequests implements AsyncHandlerInterceptor {

        private final AsyncHandlerInterceptor delegate;

        ExceptWarehouseRequests(AsyncHandlerInterceptor delegate) {
            this.delegate = delegate;
        }

        @Override
        public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
                throws Exception {
            return WarehousePaths.isWithoutOpenSession(request) || delegate.preHandle(request, response, handler);
        }

        @Override
        public void postHandle(HttpServletRequest request, HttpServletResponse response, Object handler,
                               ModelAndView modelAndView) throws Exception {
            if (!WarehousePaths.isWithoutOpenSession(request)) {
                delegate.postHandle(request, response, handler, modelAndView);
            }
        }

        @Override
        public void afterCompletion(HttpServletRequest request, HttpServletResponse response, Object handler,
                                    Exception ex) throws Exception {
            if (!WarehousePaths.isWithoutOpenSession(request)) {
                delegate.afterCompletion(request, response, handler, ex);
            }
        }

        @Override
        public void afterConcurrentHandlingStarted(HttpServletRequest request, HttpServletResponse response,
                                                   Object handler) throws Exception {
            if (!WarehousePaths.isWithoutOpenSession(request)) {
                delegate.afterConcurrentHandlingStarted(request, response, handler);
            }
        }
    }
}
