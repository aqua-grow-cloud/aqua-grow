package com.aquagrow.api.config;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.util.Arrays;
import java.util.List;

import static org.springframework.http.HttpMethod.GET;
import static org.springframework.http.HttpMethod.OPTIONS;

@Configuration
@EnableWebSecurity
@org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity
@Slf4j
public class SecurityConfig {

    /**
     * Roles that give a user access of their own. Anything else in a token, such as the roles Keycloak adds to every
     * user (offline_access, uma_authorization, default-roles-*, the account client's roles), does not count.
     */
    private static final java.util.Set<String> APP_ROLES_BESIDES_HARVESTER = java.util.Set.of(
            "ROLE_Admin", "ROLE_Manager", "ROLE_Operator", "ROLE_manager", "ROLE_pond-manager", "ROLE_feeder");

    /**
     * What harvest checkout needs: harvest logs, and reading ponds, batches and fish types (FRS-007, BRD-006).
     * A harvester-only account gets these and nothing else, so a new endpoint is closed to it until listed here.
     */
    private static final String HARVEST_LOG_PATHS = "/api/harvest-logs/**";
    private static final String[] HARVESTER_READ_PATHS = {
            "/api/ponds/**", "/api/batches/**", "/api/fish-types/**"
    };

    @Value("${cors.allowed-origins}")
    private String allowedOrigins;

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        http
                .cors(Customizer.withDefaults())
                .csrf(csrf -> csrf.disable())
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(OPTIONS, "/**").permitAll()
                        // Only the probes are public. The rest of actuator serves heap dumps and the log file, and
                        // the deployment exposes all of it, so it is closed here whatever the properties say.
                        .requestMatchers("/actuator/health/**", "/actuator/info").permitAll()
                        .requestMatchers("/actuator/**").denyAll()
                        .requestMatchers("/v3/api-docs/**", "/swagger-ui/**", "/swagger-ui.html").permitAll()
                        .requestMatchers("/api/admin/**").hasRole("Admin")
                        .requestMatchers("/api/feed-access/enrolment").hasAnyRole("Admin", "Manager")
                        .requestMatchers(HARVEST_LOG_PATHS, "/error").authenticated()
                        .requestMatchers(GET, HARVESTER_READ_PATHS).authenticated()
                        .anyRequest().access(notHarvesterOnly()))
                .oauth2ResourceServer(
                        oauth2 -> oauth2.jwt(jwt -> jwt.jwtAuthenticationConverter(jwtAuthenticationConverter())));

        return http.build();
    }

    @Bean
    public org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter jwtAuthenticationConverter() {
        org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter defaultAuthoritiesConverter = new org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter();

        org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter converter = new org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(jwt -> {
            java.util.Collection<org.springframework.security.core.GrantedAuthority> authorities = defaultAuthoritiesConverter
                    .convert(jwt);

            // 1. Extract realm_access.roles
            java.util.Map<String, Object> realmAccess = jwt.getClaimAsMap("realm_access");
            if (realmAccess != null && realmAccess.containsKey("roles")) {
                @SuppressWarnings("unchecked")
                java.util.List<String> roles = (java.util.List<String>) realmAccess.get("roles");
                authorities.addAll(roles.stream()
                        .map(role -> new org.springframework.security.core.authority.SimpleGrantedAuthority(
                                "ROLE_" + role))
                        .toList());
            }

            // 2. Extract resource_access (Client Roles)
            java.util.Map<String, Object> resourceAccess = jwt.getClaimAsMap("resource_access");
            if (resourceAccess != null) {
                resourceAccess.forEach((client, clientObject) -> {
                    if (clientObject instanceof java.util.Map) {
                        @SuppressWarnings("unchecked")
                        java.util.Map<String, Object> clientMap = (java.util.Map<String, Object>) clientObject;
                        if (clientMap.containsKey("roles")) {
                            @SuppressWarnings("unchecked")
                            java.util.List<String> roles = (java.util.List<String>) clientMap.get("roles");
                            authorities.addAll(roles.stream()
                                    .map(role -> new org.springframework.security.core.authority.SimpleGrantedAuthority(
                                            "ROLE_" + role))
                                    .toList());
                        }
                    }
                });
            }
            return authorities;
        });
        return converter;
    }

    /**
     * Denies a request from a harvester-only account: one holding {@code harvester} and none of
     * {@link #APP_ROLES_BESIDES_HARVESTER}. A user who holds {@code harvester} alongside one of those
     * keeps normal access (ADR-001 option B, FRS-007).
     */
    @Bean
    public org.springframework.security.authorization.AuthorizationManager<org.springframework.security.web.access.intercept.RequestAuthorizationContext> notHarvesterOnly() {
        return (authentication, context) -> {
            org.springframework.security.core.Authentication auth = authentication.get();
            // Spring's anonymous user reports itself as authenticated, so it has to be checked for by type
            if (auth == null || !auth.isAuthenticated()
                    || auth instanceof org.springframework.security.authentication.AnonymousAuthenticationToken) {
                return new org.springframework.security.authorization.AuthorizationDecision(false);
            }

            return new org.springframework.security.authorization.AuthorizationDecision(!isHarvesterOnly(auth));
        };
    }

    /** Whether the user holds {@code harvester} and none of {@link #APP_ROLES_BESIDES_HARVESTER}. */
    public static boolean isHarvesterOnly(org.springframework.security.core.Authentication auth) {
        java.util.Set<String> roles = auth.getAuthorities().stream()
                .map(org.springframework.security.core.GrantedAuthority::getAuthority)
                .collect(java.util.stream.Collectors.toSet());

        return roles.contains("ROLE_harvester")
                && java.util.Collections.disjoint(roles, APP_ROLES_BESIDES_HARVESTER);
    }

    @Bean
    public CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration configuration = new CorsConfiguration();

        // Parse comma-separated origins and trim whitespace
        List<String> origins = Arrays.stream(allowedOrigins.split(","))
                .map(String::trim)
                .peek(origin -> log.info("Adding Allowed Origin Pattern: {}", origin))
                .toList();

        // Use allowedOriginPatterns instead of allowedOrigins to support "*" with credentials
        configuration.setAllowedOriginPatterns(origins);
        configuration.setAllowedMethods(Arrays.asList("GET", "POST", "PUT", "DELETE", "OPTIONS"));
        configuration.setAllowedHeaders(List.of("*"));
        configuration.setExposedHeaders(List.of("Authorization"));
        configuration.setAllowCredentials(true);

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", configuration);
        return source;
    }
}
