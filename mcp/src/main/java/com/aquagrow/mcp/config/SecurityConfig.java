package com.aquagrow.mcp.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.web.SecurityFilterChain;

import static org.springframework.http.HttpMethod.OPTIONS;

/**
 * Requires a valid Keycloak-issued JWT (with a tenant_id claim) on every
 * request except health/info actuator endpoints and the OAuth protected
 * resource metadata document. Mirrors com.aquagrow.api.config.SecurityConfig
 * in aqua-grow-api, since aqua-grow-mcp is now a remote MCP endpoint
 * reachable by Claude's Custom Connectors feature and must not be
 * anonymously accessible.
 */
@Configuration
@EnableWebSecurity
public class SecurityConfig {

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http,
            @org.springframework.beans.factory.annotation.Value("${aquagrow.mcp.resource-uri}") String resourceUri,
            @org.springframework.beans.factory.annotation.Value("${spring.security.oauth2.resourceserver.jwt.issuer-uri}")
            String issuerUri) throws Exception {
        http
                .csrf(csrf -> csrf.disable())
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(OPTIONS, "/**").permitAll()
                        .requestMatchers("/actuator/**").permitAll()
                        .requestMatchers("/.well-known/**").permitAll()
                        .anyRequest().authenticated())
                .oauth2ResourceServer(oauth2 -> oauth2
                        .jwt(Customizer.withDefaults())
                        // Spring Security serves /.well-known/oauth-protected-resource itself, ahead of any
                        // controller. It must name Keycloak, or Claude tries to log in against this server.
                        .protectedResourceMetadata(metadata -> metadata.protectedResourceMetadataCustomizer(
                                builder -> builder.authorizationServer(issuerUri)))
                        .authenticationEntryPoint(new ResourceMetadataEntryPoint(resourceUri)));

        return http.build();
    }
}
