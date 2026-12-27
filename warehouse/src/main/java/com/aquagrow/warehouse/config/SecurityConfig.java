package com.aquagrow.warehouse.config;

import lombok.extern.slf4j.Slf4j;
import com.aquagrow.warehouse.security.Authorities;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimValidator;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.authorization.AuthorityAuthorizationManager;
import org.springframework.security.authorization.AuthorizationManager;
import org.springframework.security.authorization.AuthorizationManagers;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.RequestAuthorizationContext;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.util.Arrays;
import java.util.List;

import static org.springframework.http.HttpMethod.OPTIONS;
import static org.springframework.http.HttpMethod.PUT;
import static org.springframework.http.HttpMethod.GET;
import static org.springframework.http.HttpMethod.POST;

@Configuration
@EnableWebSecurity
@org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity
@Slf4j
public class SecurityConfig {

    /**
     * The warehouse's own roles. Customers are outside businesses with clients in the same realm, so these count
     * only as realm roles or as roles of the warehouse's client.
     */
    private static final java.util.Set<String> WAREHOUSE_ROLES =
            java.util.Set.of("warehouse-admin", "wh-operator", "wh_draw", "wh_return", "wh_read");

    @Value("${cors.allowed-origins}")
    private String allowedOrigins;

    @Value("${warehouse.client-id}")
    private String clientId;

    /** The api's service client: the only one whose tokens may name a company. */
    @Value("${warehouse.service-client-id}")
    private String serviceClientId;

    /** Refuses tokens issued to any other client, whatever their roles and audience. */
    @Bean
    public OAuth2TokenValidator<Jwt> authorizedPartyValidator(
            @Value("${warehouse.allowed-clients}") java.util.Set<String> allowedClients) {
        return new JwtClaimValidator<String>("azp", azp -> azp != null && allowedClients.contains(azp));
    }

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
                        .requestMatchers("/error").authenticated()
                        // Undo, return and close with no user signed in; the body names the company
                        .requestMatchers(POST, "/api/system/draws/cancel", "/api/system/access/*/close")
                        .access(serviceWith("wh_draw"))
                        .requestMatchers(POST, "/api/system/draws/*/returns").access(serviceWith("wh_return"))
                        // For a company, named by the api in headers
                        .requestMatchers(GET, "/api/me", "/api/availability", "/api/access-requests/mine",
                                "/api/usage/mine").access(serviceWith("wh_read"))
                        .requestMatchers(POST, "/api/draws/*/returns").access(serviceWith("wh_return"))
                        .requestMatchers(POST, "/api/draws", "/api/enrolment", "/api/access-requests",
                                "/api/access-requests/*/token", "/api/access-requests/*/close",
                                "/api/access-requests/*/changes")
                        .access(serviceWith("wh_draw"))
                        // Ordering feed: wh-operator as well as warehouse-admin. Receiving and payment are not ordering
                        .requestMatchers(PUT, "/api/operator/orders/*/receive", "/api/operator/orders/*/payment")
                        .access(userWith("warehouse-admin"))
                        .requestMatchers("/api/operator/orders", "/api/operator/orders/**")
                        .access(userWith("warehouse-admin", "wh-operator"))
                        .requestMatchers(GET, "/api/operator/suppliers", "/api/operator/stock")
                        .access(userWith("warehouse-admin", "wh-operator"))
                        .requestMatchers("/api/operator/**").access(userWith("warehouse-admin"))
                        .anyRequest().denyAll())
                .oauth2ResourceServer(
                        oauth2 -> oauth2.jwt(jwt -> jwt.jwtAuthenticationConverter(jwtAuthenticationConverter())));

        return http.build();
    }

    private static AuthorizationManager<RequestAuthorizationContext> serviceWith(String role) {
        return AuthorizationManagers.allOf(
                AuthorityAuthorizationManager.hasAuthority(Authorities.SERVICE_ACCOUNT),
                AuthorityAuthorizationManager.hasRole(role));
    }

    /** A person with one of these roles, never the service account. */
    private static AuthorizationManager<RequestAuthorizationContext> userWith(String... roles) {
        return AuthorizationManagers.allOf(
                AuthorizationManagers.not(
                        AuthorityAuthorizationManager.hasAuthority(Authorities.SERVICE_ACCOUNT)),
                AuthorityAuthorizationManager.hasAnyRole(roles));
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
                                    .filter(role -> client.equals(clientId) || !WAREHOUSE_ROLES.contains(role))
                                    .map(role -> new org.springframework.security.core.authority.SimpleGrantedAuthority(
                                            "ROLE_" + role))
                                    .toList());
                        }
                    }
                });
            }
            if (serviceClientId.equals(jwt.getClaimAsString("azp"))) {
                authorities.add(new org.springframework.security.core.authority.SimpleGrantedAuthority(
                        Authorities.SERVICE_ACCOUNT));
            }
            return authorities;
        });
        return converter;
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
