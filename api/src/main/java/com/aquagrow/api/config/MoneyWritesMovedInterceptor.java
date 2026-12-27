package com.aquagrow.api.config;

import com.aquagrow.api.exception.MoneyWritesMovedException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.servlet.HandlerInterceptor;

import java.util.Set;

/** Lets requests read, and refuses every other. */
final class MoneyWritesMovedInterceptor implements HandlerInterceptor {

    private static final Set<String> READS = Set.of("GET", "HEAD", "OPTIONS");

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (!READS.contains(request.getMethod())) {
            throw new MoneyWritesMovedException();
        }
        return true;
    }
}
