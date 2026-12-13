package com.aquagrow.api.config;

import jakarta.persistence.EntityManager;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpMethod;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

/**
 * Which requests reach the API for a harvester-only account (ADR-001, FRS-007, BRD-006). Runs the real filter chain
 * with tokens shaped like Keycloak's. No controller is loaded, so a request that is let through ends in an error other
 * than 401 or 403.
 */
@WebMvcTest(controllers = HarvesterAccessTest.class)
@Import(SecurityConfig.class)
class HarvesterAccessTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private SecurityConfig securityConfig;
    @MockitoBean private EntityManager entityManager;

    @ParameterizedTest
    @CsvSource({
            "GET,/api/harvest-logs", "POST,/api/harvest-logs", "PUT,/api/harvest-logs/1", "DELETE,/api/harvest-logs/1",
            "GET,/api/harvest-logs/batch/1", "GET,/api/ponds", "GET,/api/ponds/1/available-fish-stock",
            "GET,/api/batches", "GET,/api/batches/1", "GET,/api/fish-types"
    })
    void aHarvesterCanDoWhatCheckoutNeeds(String method, String path) throws Exception {
        assertThat(status(method, path, keycloakToken("harvester"))).isNotIn(401, 403);
    }

    @ParameterizedTest
    @CsvSource({
            "GET,/api/feed-stock", "GET,/api/employees", "GET,/api/salary-payments", "GET,/api/suppliers",
            "GET,/api/expenditures", "GET,/api/feed-orders", "GET,/api/feed-logs", "GET,/api/sample-logs",
            "GET,/api/monitoring-logs", "GET,/api/fish-stock-events", "GET,/api/anything-added-later",
            "POST,/api/ponds", "PUT,/api/ponds/1", "DELETE,/api/ponds/1", "POST,/api/batches",
            "PATCH,/api/batches/1/status", "DELETE,/api/fish-types/1"
    })
    void aHarvesterCannotDoAnythingElse(String method, String path) throws Exception {
        assertThat(status(method, path, keycloakToken("harvester"))).isEqualTo(403);
    }

    @ParameterizedTest
    @ValueSource(strings = {"Admin", "Manager", "Operator", "manager", "pond-manager", "feeder"})
    void aHarvesterWithAnAppRoleKeepsFullAccess(String role) throws Exception {
        assertThat(status("GET", "/api/expenditures", keycloakToken("harvester", role))).isNotIn(401, 403);
    }

    @ParameterizedTest
    @ValueSource(strings = {"/api/expenditures", "/api/feed-stock"})
    void aUserWithoutTheHarvesterRoleIsUnaffected(String path) throws Exception {
        assertThat(status("GET", path, keycloakToken())).isNotIn(401, 403);
    }

    @ParameterizedTest
    @ValueSource(strings = {"/api/harvest-logs", "/api/expenditures", "/api/ponds", "/api/feed-stock", "/api/employees",
            "/api/salary-payments", "/api/suppliers"})
    void anAnonymousRequestIsRejected(String path) throws Exception {
        assertThat(mockMvc.perform(request(HttpMethod.GET, path)).andReturn().getResponse().getStatus()).isEqualTo(401);
    }

    /** A heap dump holds the database password and live tokens; the log file holds every farm's data. */
    @ParameterizedTest
    @ValueSource(strings = {"/actuator", "/actuator/heapdump", "/actuator/logfile", "/actuator/env",
            "/actuator/loggers", "/actuator/threaddump"})
    void nobodyReachesActuatorInternals(String path) throws Exception {
        assertThat(mockMvc.perform(request(HttpMethod.GET, path)).andReturn().getResponse().getStatus()).isEqualTo(401);
        assertThat(status("GET", path, keycloakToken("Admin"))).isEqualTo(403);
    }

    @ParameterizedTest
    @ValueSource(strings = {"/actuator/health", "/actuator/health/liveness", "/actuator/health/readiness",
            "/actuator/info"})
    void healthProbesNeedNoToken(String path) throws Exception {
        assertThat(mockMvc.perform(request(HttpMethod.GET, path)).andReturn().getResponse().getStatus())
                .isNotIn(401, 403);
    }

    private int status(String method, String path, RequestPostProcessor token) throws Exception {
        return mockMvc.perform(request(HttpMethod.valueOf(method), path).with(token))
                .andReturn().getResponse().getStatus();
    }

    /** Keycloak adds default realm roles and the account client's roles to every user. */
    private RequestPostProcessor keycloakToken(String... appRoles) {
        List<String> realmRoles = new ArrayList<>(List.of("default-roles-aqua-grow", "offline_access",
                "uma_authorization"));
        realmRoles.addAll(List.of(appRoles));
        return jwt()
                .jwt(token -> token
                        .claim("tenant_id", "farm-1")   // TenantFilter rejects a token without one
                        .claim("realm_access", Map.of("roles", realmRoles))
                        .claim("resource_access", Map.of("account",
                                Map.of("roles", List.of("manage-account", "view-profile")))))
                .authorities(token -> securityConfig.jwtAuthenticationConverter().convert(token).getAuthorities());
    }
}
