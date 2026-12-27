package com.aquagrow.finance.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/** Binds the {@link Caller} of a signed-in request, from the token alone. Roles are checked by {@code SecurityConfig}. */
@Component
@Slf4j
public class CallerFilter extends OncePerRequestFilter {

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        try {
            Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
            if (authentication != null && authentication.getPrincipal() instanceof Jwt jwt) {
                Caller caller = callerFor(jwt);
                if (caller.tenantId() == null) {
                    log.warn("No tenant for the request of: {}", authentication.getName());
                    response.sendError(HttpServletResponse.SC_FORBIDDEN, "No Tenant ID found in token");
                    return;
                }
                CallerContext.set(caller);
            }
            chain.doFilter(request, response);
        } finally {
            // Always clear, so that nothing leaks to the next request on this thread
            CallerContext.clear();
        }
    }

    static Caller callerFor(Jwt jwt) {
        String userName = claim(jwt, "preferred_username");
        return new Caller(claim(jwt, "tenant_id"), claim(jwt, "parent_tenant_id"),
                userName != null ? userName : jwt.getSubject());
    }

    private static String claim(Jwt jwt, String name) {
        String value = jwt.getClaimAsString(name);
        return StringUtils.hasText(value) ? value : null;
    }
}
