package com.aquagrow.api.config;

import com.aquagrow.api.controller.HarvestLogController;
import com.aquagrow.api.finance.HarvestPaymentCheck;
import com.aquagrow.api.model.HarvestLog;
import com.aquagrow.api.service.HarvestService;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

/** A harvester-only account does not receive the money worked out from a harvest (BRD-006). */
@WebMvcTest(controllers = HarvestLogController.class)
@Import(SecurityConfig.class)
class HarvesterResponseTest {

    private static final List<String> HIDDEN = List.of("finalRate", "commission", "revenue");

    @Autowired private MockMvc mockMvc;
    @Autowired private SecurityConfig securityConfig;
    @MockitoBean private HarvestService harvestService;
    @MockitoBean private HarvestPaymentCheck paymentCheck;
    @MockitoBean private EntityManager entityManager;

    private final JsonMapper json = JsonMapper.builder().build();

    private final HarvestLog harvest = HarvestLog.builder()
            .id("harvest-1").batchId("batch-1").pondId("pond-1").fishTypeId("type-1").date(LocalDate.of(2026, 1, 1))
            .biomassWeight(50.0).count(100).avgWeightGrams(500.0).basicRate(100.0).finalRate(90.0)
            .discountWeight(2.5).actualWeight(47.5).commissionRate(0.2).commission(8.55).revenue(4266.45)
            .buyer("Oceanic Exports").isFinal(false).tenantId("farm-1")
            .build();

    @BeforeEach
    void stubService() {
        when(harvestService.getAllHarvestLogs(any(), any(), any())).thenReturn(List.of(harvest));
        when(harvestService.getHarvestLogsByBatch(any())).thenReturn(List.of(harvest));
        when(harvestService.recordHarvest(any())).thenReturn(harvest);
        when(harvestService.updateHarvestLog(any(), any())).thenReturn(harvest);
    }

    @ParameterizedTest
    @CsvSource({
            "GET,/api/harvest-logs", "GET,/api/harvest-logs/batch/batch-1",
            "POST,/api/harvest-logs", "PUT,/api/harvest-logs/harvest-1"
    })
    void aHarvesterGetsEveryFieldButTheWorkedOutMoney(String method, String path) throws Exception {
        JsonNode expected = body(method, path, keycloakToken("Manager"));
        HIDDEN.forEach(field -> {
            JsonNode log = expected.isArray() ? expected.get(0) : expected;
            assertThat(log.has(field)).as(field).isTrue();
            ((ObjectNode) log).remove(field);
        });

        assertThat(body(method, path, keycloakToken("harvester"))).isEqualTo(expected);
    }

    @ParameterizedTest
    @CsvSource({"harvester,Admin", "harvester,Manager", "harvester,Operator", "harvester,feeder", "Operator,Operator"})
    void anyoneWithAnAppRoleGetsTheMoney(String first, String second) throws Exception {
        JsonNode log = body("GET", "/api/harvest-logs", keycloakToken(first, second)).get(0);

        assertThat(log.get("finalRate").asDouble()).isEqualTo(90.0);
        assertThat(log.get("commission").asDouble()).isEqualTo(8.55);
        assertThat(log.get("revenue").asDouble()).isEqualTo(4266.45);
    }

    private JsonNode body(String method, String path, RequestPostProcessor token) throws Exception {
        var response = mockMvc.perform(request(HttpMethod.valueOf(method), path).with(token)
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andReturn().getResponse();
        assertThat(response.getStatus()).isEqualTo(200);
        return json.readTree(response.getContentAsString());
    }

    private RequestPostProcessor keycloakToken(String... appRoles) {
        List<String> realmRoles = new ArrayList<>(List.of("default-roles-aqua-grow", "offline_access"));
        realmRoles.addAll(List.of(appRoles));
        return jwt()
                .jwt(token -> token
                        .claim("tenant_id", "farm-1")   // TenantFilter rejects a token without one
                        .claim("realm_access", Map.of("roles", realmRoles)))
                .authorities(token -> securityConfig.jwtAuthenticationConverter().convert(token).getAuthorities());
    }
}
