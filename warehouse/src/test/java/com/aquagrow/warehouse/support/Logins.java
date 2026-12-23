package com.aquagrow.warehouse.support;

import com.aquagrow.warehouse.security.Authorities;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;

/** The api's service account, as it signs in. */
public final class Logins {

    private Logins() {
    }

    private static RequestPostProcessor service() {
        return jwt().jwt(j -> j.subject("api")).authorities(
                new SimpleGrantedAuthority(Authorities.SERVICE_ACCOUNT), new SimpleGrantedAuthority("ROLE_wh_read"),
                new SimpleGrantedAuthority("ROLE_wh_draw"), new SimpleGrantedAuthority("ROLE_wh_return"));
    }

    /** Calling for this account of this company. */
    public static RequestPostProcessor farmApp(String accountId, String companyId) {
        return request -> {
            request.addHeader("X-Company-Id", companyId);
            request.addHeader("X-Account-Id", accountId);
            return service().postProcessRequest(request);
        };
    }

    /** Calling with no user signed in: no company in headers. */
    public static RequestPostProcessor recovery() {
        return service();
    }
}
