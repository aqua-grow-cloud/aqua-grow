package com.aquagrow.warehouse.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Collection;

/**
 * Binds the {@link Caller} of a signed-in request. A login without a tenant claim is refused, except the system
 * login, which has none; which paths each may reach is decided by {@code SecurityConfig}.
 */
@Component
@Slf4j
public class CallerFilter extends OncePerRequestFilter {

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        try {
            Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
            if (authentication != null && authentication.getPrincipal() instanceof Jwt jwt) {
                Caller caller = callerFor(jwt, authentication.getAuthorities());
                if (caller.companyId() == null && !caller.system()) {
                    log.warn("No tenant_id claim found in JWT for user: {}", authentication.getName());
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

    static Caller callerFor(Jwt jwt, Collection<? extends GrantedAuthority> authorities) {
        String accountId = claim(jwt, "tenant_id");
        String parentId = accountId == null ? null : claim(jwt, "parent_tenant_id");
        return new Caller(accountId,
                parentId != null ? parentId : accountId,
                claim(jwt, parentId != null ? "parent_tenant_name" : "tenant_name"),
                hasRole(authorities, "warehouse-admin"),
                hasRole(authorities, "warehouse-system"));
    }

    private static String claim(Jwt jwt, String name) {
        String value = jwt.getClaimAsString(name);
        return StringUtils.hasText(value) ? value : null;
    }

    private static boolean hasRole(Collection<? extends GrantedAuthority> authorities, String role) {
        return authorities.stream().anyMatch(a -> ("ROLE_" + role).equals(a.getAuthority()));
    }
}
