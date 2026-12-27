package com.aquagrow.finance.support;

import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;

/** People signed in to the farm's login. */
public final class Logins {

    private Logins() {
    }

    public static RequestPostProcessor manager(String tenantId) {
        return role("Manager", tenantId);
    }

    public static RequestPostProcessor role(String role, String tenantId) {
        return jwt().jwt(j -> j.claim("tenant_id", tenantId).claim("preferred_username", "ravi"))
                .authorities(new SimpleGrantedAuthority("ROLE_" + role));
    }

    /** A manager of a branch of {@code parentId}. */
    public static RequestPostProcessor branchManager(String tenantId, String parentId) {
        return jwt().jwt(j -> j.claim("tenant_id", tenantId).claim("parent_tenant_id", parentId)
                        .claim("preferred_username", "ravi"))
                .authorities(new SimpleGrantedAuthority("ROLE_Manager"));
    }

    public static RequestPostProcessor managerWithoutTenant() {
        return jwt().authorities(new SimpleGrantedAuthority("ROLE_Manager"));
    }
}
