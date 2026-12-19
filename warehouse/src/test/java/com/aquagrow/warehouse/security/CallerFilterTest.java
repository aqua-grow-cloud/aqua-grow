package com.aquagrow.warehouse.security;

import com.aquagrow.warehouse.config.SecurityConfig;
import org.junit.jupiter.api.Test;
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
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = CallerFilterTest.Probe.class)
@Import({SecurityConfig.class, CallerFilterTest.Probe.class})
class CallerFilterTest {

    @RestController
    static class Probe {
        @GetMapping({"/api/probe", "/api/operator/probe", "/api/system/probe"})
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
        return CallerFilter.callerFor(jwt, authorities);
    }

    private static RequestPostProcessor login(Map<String, String> claims, String... roles) {
        return jwt().jwt(j -> claims.forEach(j::claim))
                .authorities(Arrays.stream(roles)
                        .<GrantedAuthority>map(r -> new SimpleGrantedAuthority("ROLE_" + r)).toList());
    }

    private static RequestPostProcessor companyUser() {
        return login(Map.of("tenant_id", "c1"), "Admin");
    }

    private static RequestPostProcessor operator() {
        return login(Map.of("tenant_id", "op"), "warehouse-admin");
    }

    private static RequestPostProcessor systemLogin() {
        return login(Map.of(), "warehouse-system");
    }

    private static RequestPostProcessor jwtWithoutTenant() {
        return login(Map.of());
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
    void rolesMakeTheCallerAnOperatorOrTheSystem() {
        assertThat(callerFor(claims("tenant_id", "op"), "warehouse-admin").operator()).isTrue();
        assertThat(callerFor(claims(), "warehouse-system"))
                .isEqualTo(new Caller(null, null, null, false, true));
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
        assertThat(rolesGranted("realm_access", roles("warehouse-admin", "warehouse-system", "Admin")))
                .contains("ROLE_warehouse-admin", "ROLE_warehouse-system", "ROLE_Admin");
    }

    @Test
    void warehouseRolesAreReadFromTheWarehousesOwnClient() {
        assertThat(rolesGranted("resource_access",
                Map.of("aqua-grow-warehouse", roles("warehouse-admin", "warehouse-system"))))
                .contains("ROLE_warehouse-admin", "ROLE_warehouse-system");
    }

    /** Customers are outside businesses in the same realm: a role on their own client must not count. */
    @Test
    void anotherClientsRolesDoNotMakeAnOperator() {
        assertThat(rolesGranted("resource_access", Map.of("farm-client", roles("warehouse-admin", "Manager"))))
                .containsExactly("ROLE_Manager");
    }

    @Test
    void anotherClientsRolesDoNotMakeTheSystem() {
        assertThat(rolesGranted("resource_access", Map.of("farm-client", roles("warehouse-system"))))
                .isEmpty();
    }

    @Test
    void theCallerIsBoundForTheRequestAndClearedAfterIt() throws Exception {
        mvc.perform(get("/api/probe").with(login(Map.of("tenant_id", "b1", "parent_tenant_id", "p1"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accountId").value("b1"))
                .andExpect(jsonPath("$.companyId").value("p1"));

        assertThat(CallerContext.get()).isNull();
    }

    @Test
    void aLoginWithoutATenantIsRefused() throws Exception {
        mvc.perform(get("/api/me").with(jwtWithoutTenant())).andExpect(status().isForbidden());
        mvc.perform(get("/api/operator/probe").with(login(Map.of(), "warehouse-admin")))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/system/probe").with(jwtWithoutTenant())).andExpect(status().isForbidden());
    }

    @Test
    void anonymousRequestsAreRefused() throws Exception {
        mvc.perform(get("/api/probe")).andExpect(status().isUnauthorized());
    }

    @Test
    void onlyTheOperatorReachesOperatorPaths() throws Exception {
        mvc.perform(get("/api/operator/companies").with(companyUser())).andExpect(status().isForbidden());
        mvc.perform(get("/api/operator/probe").with(operator()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.operator").value(true));
    }

    @Test
    void theSystemLoginReachesOnlySystemPaths() throws Exception {
        mvc.perform(get("/api/system/probe").with(systemLogin()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.system").value(true));
        mvc.perform(get("/api/probe").with(systemLogin())).andExpect(status().isForbidden());
        mvc.perform(get("/api/operator/probe").with(systemLogin())).andExpect(status().isForbidden());
        mvc.perform(get("/api/probe").with(login(Map.of("tenant_id", "c1"), "warehouse-system")))
                .andExpect(status().isForbidden());
    }

    @Test
    void onlyTheSystemLoginReachesSystemPaths() throws Exception {
        mvc.perform(get("/api/system/probe").with(companyUser())).andExpect(status().isForbidden());
        mvc.perform(get("/api/system/probe").with(operator())).andExpect(status().isForbidden());
    }

    @Test
    void actuatorIsClosedExceptTheProbes() throws Exception {
        mvc.perform(get("/actuator/heapdump").with(operator())).andExpect(status().isForbidden());
    }
}
