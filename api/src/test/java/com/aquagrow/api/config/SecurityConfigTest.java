package com.aquagrow.api.config;

import org.junit.jupiter.api.Test;
import org.springframework.security.authorization.AuthorizationManager;
import org.springframework.security.authorization.AuthorizationResult;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.web.access.intercept.RequestAuthorizationContext;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Unit tests for the {@code harvester}-only authorization rule (ADR-001
 * option B, FRS-007). Exercises {@link SecurityConfig#notHarvesterOnly()}
 * directly rather than through a full web security slice, since the
 * decision logic doesn't depend on the servlet/filter chain.
 */
class SecurityConfigTest {

    private final AuthorizationManager<RequestAuthorizationContext> notHarvesterOnly =
            new SecurityConfig().notHarvesterOnly();

    @Test
    void deniesWhenOnlyRoleIsHarvester() {
        AuthorizationResult decision = notHarvesterOnly.authorize(() -> authWithRoles("ROLE_harvester"), null);

        assertThat(decision.isGranted()).isFalse();
    }

    @Test
    void allowsWhenHarvesterHeldAlongsideAnotherRole() {
        AuthorizationResult decision = notHarvesterOnly.authorize(
                () -> authWithRoles("ROLE_harvester", "ROLE_Admin"), null);

        assertThat(decision.isGranted()).isTrue();
    }

    @Test
    void allowsWhenNoHarvesterRoleAtAll() {
        AuthorizationResult decision = notHarvesterOnly.authorize(() -> authWithRoles("ROLE_Admin"), null);

        assertThat(decision.isGranted()).isTrue();
    }

    @Test
    void deniesWhenUnauthenticated() {
        AuthorizationResult decision = notHarvesterOnly.authorize(() -> null, null);

        assertThat(decision.isGranted()).isFalse();
    }

    @Test
    void deniesSpringsAnonymousUser() {
        // It reports itself as authenticated, so the rule has to check for it
        AuthorizationResult decision = notHarvesterOnly.authorize(() -> new AnonymousAuthenticationToken(
                "key", "anonymousUser", List.of(new SimpleGrantedAuthority("ROLE_ANONYMOUS"))), null);

        assertThat(decision.isGranted()).isFalse();
    }

    @Test
    void ignoresNonRoleScopesWhenDecidingHarvesterOnly() {
        // A non-role "scope" authority alongside ROLE_harvester must not make
        // the request look like it has "another role" — only ROLE_* authorities
        // count as business roles for this decision.
        AuthorizationResult decision = notHarvesterOnly.authorize(
                () -> authWithRoles("ROLE_harvester", "SCOPE_openid"), null);

        assertThat(decision.isGranted()).isFalse();
    }

    private Authentication authWithRoles(String... authorities) {
        List<GrantedAuthority> grantedAuthorities = List.of(authorities).stream()
                .map(a -> (GrantedAuthority) new SimpleGrantedAuthority(a))
                .toList();
        Jwt jwt = Jwt.withTokenValue("token")
                .header("alg", "none")
                .claim("sub", "user-1")
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(3600))
                .build();
        return new JwtAuthenticationToken(jwt, grantedAuthorities);
    }
}
