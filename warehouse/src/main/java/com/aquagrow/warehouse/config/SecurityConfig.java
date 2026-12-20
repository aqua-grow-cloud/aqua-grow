package com.aquagrow.warehouse.config;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.authorization.AuthenticatedAuthorizationManager;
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
            java.util.Set.of("warehouse-admin", "warehouse-system");

    @Value("${cors.allowed-origins}")
    private String allowedOrigins;

    @Value("${warehouse.client-id}")
    private String clientId;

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
                        // The system login (the api's own) reaches /api/system/** and nothing else
                        .requestMatchers("/api/system/**").hasRole("warehouse-system")
                        .requestMatchers("/api/operator/**")
                        .access(AuthorizationManagers.allOf(
                                AuthorityAuthorizationManager.hasRole("warehouse-admin"), notSystem()))
                        .requestMatchers("/api/enrolment")
                        .access(AuthorizationManagers.allOf(
                                AuthorityAuthorizationManager.hasAnyRole("Admin", "Manager"), notSystem()))
                        .anyRequest().access(notSystem()))
                .oauth2ResourceServer(
                        oauth2 -> oauth2.jwt(jwt -> jwt.jwtAuthenticationConverter(jwtAuthenticationConverter())));

        return http.build();
    }

    /** A signed-in user who is not the system login. */
    private static AuthorizationManager<RequestAuthorizationContext> notSystem() {
        AuthorizationManager<RequestAuthorizationContext> system =
                AuthorityAuthorizationManager.hasRole("warehouse-system");
        return AuthorizationManagers.allOf(
                AuthenticatedAuthorizationManager.authenticated(),
                AuthorizationManagers.not(system));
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
