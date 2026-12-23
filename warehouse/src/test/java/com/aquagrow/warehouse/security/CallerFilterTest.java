package com.aquagrow.warehouse.security;

import com.aquagrow.warehouse.config.SecurityConfig;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.http.HttpMethod;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = CallerFilterTest.Probe.class)
@Import({SecurityConfig.class, CallerFilterTest.Probe.class})
class CallerFilterTest {

    @RestController
    static class Probe {
        @GetMapping({"/api/me", "/api/operator/orders"})
        Caller caller() {
            return CallerContext.get();
        }
    }

    @Autowired MockMvc mvc;
    @Autowired JwtAuthenticationConverter converter;

    private static Jwt claims(String... pairs) {
        Jwt.Builder builder = Jwt.withTokenValue("token").header("alg", "none").subject("user");
        for (int i = 0; i < pairs.length; i += 2) {
            builder.claim(pairs[i], pairs[i + 1]);
        }
        return builder.build();
    }

    private static Caller callerFor(Jwt jwt, String... roles) {
        List<GrantedAuthority> authorities = Arrays.stream(roles)
                .<GrantedAuthority>map(r -> new SimpleGrantedAuthority("ROLE_" + r)).toList();
        return CallerFilter.callerFor(jwt, authorities, new MockHttpServletRequest());
    }

    private static RequestPostProcessor login(Map<String, String> claims, String... roles) {
        return jwt().jwt(j -> claims.forEach(j::claim))
                .authorities(Arrays.stream(roles)
                        .<GrantedAuthority>map(r -> new SimpleGrantedAuthority("ROLE_" + r)).toList());
    }

    /** The api's service account holding these roles, naming no company. */
    private static RequestPostProcessor service(String... roles) {
        return jwt().authorities(java.util.stream.Stream.concat(
                java.util.stream.Stream.of(Authorities.SERVICE_ACCOUNT),
                Arrays.stream(roles).map(r -> "ROLE_" + r))
                .<GrantedAuthority>map(SimpleGrantedAuthority::new).toList());
    }

    @Test
    void aBranchBelongsToItsParentCompany() {
        Caller caller = callerFor(claims("tenant_id", "b1", "parent_tenant_id", "p1",
                "tenant_name", "Branch", "parent_tenant_name", "Parent"));

        assertThat(caller).isEqualTo(new Caller("b1", "p1", "Parent", false, false));
    }

    @Test
    void aTenantWithoutAParentIsItsOwnCompany() {
        assertThat(callerFor(claims("tenant_id", "t1", "tenant_name", "Farm")))
                .isEqualTo(new Caller("t1", "t1", "Farm", false, false));
        assertThat(callerFor(claims("tenant_id", "t1", "parent_tenant_id", " ")).companyId()).isEqualTo("t1");
    }

    @Test
    void eitherOperatorRoleMakesAnOperator() {
        assertThat(callerFor(claims("tenant_id", "op"), "warehouse-admin").operator()).isTrue();
        assertThat(callerFor(claims("tenant_id", "op"), "wh-operator").operator()).isTrue();
        assertThat(callerFor(claims("tenant_id", "t1"), "Admin").operator()).isFalse();
    }

    @Test
    void theServiceAccountNamesTheCompanyInHeaders() throws Exception {
        mvc.perform(get("/api/me").with(service("wh_read")).header("X-Company-Id", "p1")
                        .header("X-Account-Id", "b1").header("X-Company-Name", "Blue%20Farm"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.companyId").value("p1"))
                .andExpect(jsonPath("$.accountId").value("b1"))
                .andExpect(jsonPath("$.companyName").value("Blue Farm"))
                .andExpect(jsonPath("$.system").value(true));
    }

    @Test
    void theHeadersAreIgnoredFromAnyoneElse() throws Exception {
        mvc.perform(get("/api/operator/orders").with(login(Map.of("tenant_id", "op"), "wh-operator"))
                        .header("X-Company-Id", "victim"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.companyId").value("op"));
    }

    @Test
    void theServiceAccountMustNameACompany() throws Exception {
        mvc.perform(get("/api/me").with(service("wh_read"))).andExpect(status().isForbidden());
    }

    @Test
    void aUserCannotCallAsACompanyWhateverTheirRoles() throws Exception {
        mvc.perform(get("/api/me").with(login(Map.of("tenant_id", "c1"), "Admin", "wh_read")))
                .andExpect(status().isForbidden());
    }

    @Test
    void nobodySignedInIsRefused() throws Exception {
        mvc.perform(get("/api/me")).andExpect(status().isUnauthorized());
    }

    @ParameterizedTest
    @CsvSource({
            "GET,/api/me,wh_read", "GET,/api/availability,wh_read", "GET,/api/usage/mine,wh_read",
            "GET,/api/access-requests/mine,wh_read", "POST,/api/enrolment,wh_draw", "POST,/api/draws,wh_draw",
            "POST,/api/access-requests,wh_draw", "POST,/api/access-requests/a/token,wh_draw",
            "POST,/api/access-requests/a/close,wh_draw", "POST,/api/draws/i/returns,wh_return",
            "POST,/api/system/draws/cancel,wh_draw", "POST,/api/system/draws/i/returns,wh_return",
            "POST,/api/system/access/a/close,wh_draw"})
    void eachOperationNeedsItsOwnRole(String method, String path, String role) throws Exception {
        String[] others = java.util.stream.Stream.of("wh_read", "wh_draw", "wh_return")
                .filter(r -> !r.equals(role)).toArray(String[]::new);

        mvc.perform(request(HttpMethod.valueOf(method), path).with(service(others)).header("X-Company-Id", "c1"))
                .andExpect(status().isForbidden());
        // Past security the probe has no such mapping or answers: anything but refused
        mvc.perform(request(HttpMethod.valueOf(method), path).with(service(role)).header("X-Company-Id", "c1"))
                .andExpect(result -> assertThat(result.getResponse().getStatus()).isNotIn(401, 403));
    }

    @ParameterizedTest
    @CsvSource({
            "GET,/api/operator/orders,true", "POST,/api/operator/orders,true",
            "PUT,/api/operator/orders/o/confirm,true", "DELETE,/api/operator/orders/o,true",
            "GET,/api/operator/orders/o/message,true", "GET,/api/operator/suppliers,true",
            "GET,/api/operator/stock,true", "PUT,/api/operator/orders/o/receive,false",
            "PUT,/api/operator/orders/o/payment,false", "POST,/api/operator/suppliers,false",
            "POST,/api/operator/stock/adjustments,false", "GET,/api/operator/usage,false",
            "POST,/api/operator/companies/c/approve,false"})
    void whOperatorOrdersFeedAndNoMore(String method, String path, boolean allowed) throws Exception {
        var operator = login(Map.of("tenant_id", "op"), "wh-operator");

        mvc.perform(request(HttpMethod.valueOf(method), path).with(operator))
                .andExpect(result -> assertThat(result.getResponse().getStatus() == 403).isEqualTo(!allowed));
    }

    @Test
    void theServiceAccountIsNeverAnOperator() throws Exception {
        mvc.perform(get("/api/operator/orders").with(service("wh-operator", "warehouse-admin"))
                        .header("X-Company-Id", "c1"))
                .andExpect(status().isForbidden());
    }

    @Test
    void onlyTheServiceClientsTokensAreTheServiceAccount() {
        assertThat(authoritiesFor("azp", "aqua-grow-api-warehouse")).contains(Authorities.SERVICE_ACCOUNT);
        assertThat(authoritiesFor("azp", "aqua-grow-warehouse")).doesNotContain(Authorities.SERVICE_ACCOUNT);
    }

    private List<String> authoritiesFor(String claim, Object value) {
        Jwt jwt = Jwt.withTokenValue("token").header("alg", "none").claim(claim, value).build();
        return converter.convert(jwt).getAuthorities().stream().map(GrantedAuthority::getAuthority).toList();
    }

    private List<String> rolesGranted(String claim, Object value) {
        Jwt jwt = Jwt.withTokenValue("token").header("alg", "none").claim(claim, value).build();
        return converter.convert(jwt).getAuthorities().stream().map(GrantedAuthority::getAuthority)
                .filter(a -> a.startsWith("ROLE_")).toList();
    }

    private static Map<String, Object> roles(String... roles) {
        return Map.of("roles", List.of(roles));
    }

    @Test
    void warehouseRolesAreReadFromRealmRoles() {
        assertThat(rolesGranted("realm_access", roles("warehouse-admin", "wh_draw", "Admin")))
                .contains("ROLE_warehouse-admin", "ROLE_wh_draw", "ROLE_Admin");
    }

    @Test
    void warehouseRolesAreReadFromTheWarehousesOwnClient() {
        assertThat(rolesGranted("resource_access",
                Map.of("aqua-grow-warehouse", roles("warehouse-admin", "wh_draw"))))
                .contains("ROLE_warehouse-admin", "ROLE_wh_draw");
    }

    /** Customers are outside businesses in the same realm: a role on their own client must not count. */

    @Test
    void anotherClientsRolesDoNotMakeAnOperator() {
        assertThat(rolesGranted("resource_access", Map.of("farm-client", roles("warehouse-admin", "Manager"))))
                .containsExactly("ROLE_Manager");
    }

    @Test
    void anotherClientsRolesDoNotMakeTheSystem() {
        assertThat(rolesGranted("resource_access", Map.of("farm-client", roles("wh_draw"))))
                .isEmpty();
    }
}
