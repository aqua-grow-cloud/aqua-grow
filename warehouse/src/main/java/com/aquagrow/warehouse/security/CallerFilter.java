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
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Collection;

/**
 * Binds the {@link Caller} of a signed-in request. A user's company comes from the token's tenant claims. The api's
 * service account has none: it names the company in headers, which are read from that account alone. Which paths each
 * may reach is decided by {@code SecurityConfig}.
 */
@Component
@Slf4j
public class CallerFilter extends OncePerRequestFilter {

    private static final int MAX_ID_LENGTH = 255;

    /** The service account's calls that name their company in the body instead. */
    private static final String RECOVERY_PATHS = "/api/system/";

    private static final String OPERATOR_PATHS = "/api/operator/";

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        try {
            Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
            if (authentication != null && authentication.getPrincipal() instanceof Jwt jwt) {
                Caller caller = callerFor(jwt, authentication.getAuthorities(), request);
                String path = request.getRequestURI().substring(request.getContextPath().length());
                boolean recovery = caller.system() && path.startsWith(RECOVERY_PATHS);
                // An operator needs no company: their records name the operator tenant. With none, such a login
                // is also refused by the api, so it reaches no farm
                boolean operating = caller.operator() && path.startsWith(OPERATOR_PATHS);
                if (caller.companyId() == null && !recovery && !operating) {
                    log.warn("No company for the request of: {}", authentication.getName());
                    response.sendError(HttpServletResponse.SC_FORBIDDEN,
                            caller.system() ? "No company named" : "No Tenant ID found in token");
                    return;
                }
                if (caller.system() && !recovery) {
                    log.info("Service call for company {}, account {}, user {}: {} {}", caller.companyId(),
                            caller.accountId(), header(request, "X-User-Id"), request.getMethod(),
                            request.getRequestURI());
                }
                CallerContext.set(caller);
            }
            chain.doFilter(request, response);
        } finally {
            // Always clear, so that nothing leaks to the next request on this thread
            CallerContext.clear();
        }
    }

    static Caller callerFor(Jwt jwt, Collection<? extends GrantedAuthority> authorities, HttpServletRequest request) {
        if (has(authorities, Authorities.SERVICE_ACCOUNT)) {
            String companyId = header(request, "X-Company-Id");
            String accountId = companyId == null ? null : header(request, "X-Account-Id");
            return new Caller(accountId != null ? accountId : companyId, companyId,
                    companyId == null ? null : decoded(request.getHeader("X-Company-Name")), false, true);
        }
        String accountId = claim(jwt, "tenant_id");
        String parentId = accountId == null ? null : claim(jwt, "parent_tenant_id");
        return new Caller(accountId,
                parentId != null ? parentId : accountId,
                claim(jwt, parentId != null ? "parent_tenant_name" : "tenant_name"),
                has(authorities, "ROLE_warehouse-admin") || has(authorities, "ROLE_wh-operator"),
                false);
    }

    private static String header(HttpServletRequest request, String name) {
        String value = request.getHeader(name);
        return StringUtils.hasText(value) && value.length() <= MAX_ID_LENGTH ? value.trim() : null;
    }

    private static String decoded(String name) {
        if (!StringUtils.hasText(name)) {
            return null;
        }
        try {
            String value = URLDecoder.decode(name, StandardCharsets.UTF_8).trim();
            return value.isEmpty() || value.length() > MAX_ID_LENGTH ? null : value;
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static String claim(Jwt jwt, String name) {
        String value = jwt.getClaimAsString(name);
        return StringUtils.hasText(value) ? value : null;
    }

    private static boolean has(Collection<? extends GrantedAuthority> authorities, String authority) {
        return authorities.stream().anyMatch(a -> authority.equals(a.getAuthority()));
    }
}
