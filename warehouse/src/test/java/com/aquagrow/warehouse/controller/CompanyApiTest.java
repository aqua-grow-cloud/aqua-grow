package com.aquagrow.warehouse.controller;

import com.aquagrow.warehouse.support.PostgresContainerConfig;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The company endpoints through the whole application, so that the tenant filter, the guard and the session that
 * lasts for the whole request are all in play.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(PostgresContainerConfig.class)
class CompanyApiTest {

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;

    @BeforeEach
    void emptyTheTable() {
        jdbc.update("delete from warehouse.companies");
    }

    private static RequestPostProcessor operator() {
        return jwt().jwt(j -> j.claim("tenant_id", "operator"))
                .authorities(new SimpleGrantedAuthority("ROLE_warehouse-admin"));
    }

    private static RequestPostProcessor companyUser(String companyId) {
        return jwt().jwt(j -> j.claim("tenant_id", companyId))
                .authorities(new SimpleGrantedAuthority("ROLE_Admin"));
    }

    private ResultActions enrol(String body, RequestPostProcessor login) throws Exception {
        return mvc.perform(post("/api/operator/companies").with(login)
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private void expectMyStatus(String companyId, String expected) throws Exception {
        mvc.perform(get("/api/me").with(companyUser(companyId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value(expected));
    }

    @Test
    void anUnknownCompanyIsNotEnrolled() throws Exception {
        expectMyStatus("c1", "NOT_ENROLLED");
    }

    @Test
    void theOperatorEnrolsSwitchesOnAndSuspendsACompany() throws Exception {
        enrol("{\"companyId\":\"c1\",\"name\":\"Blue Farm\"}", operator())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.companyId").value("c1"))
                .andExpect(jsonPath("$.name").value("Blue Farm"))
                .andExpect(jsonPath("$.status").value("ENROLLED"));
        expectMyStatus("c1", "ENROLLED");
        expectMyStatus("c2", "NOT_ENROLLED");

        mvc.perform(post("/api/operator/companies/c1/switch-on").with(operator()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACTIVE"));
        expectMyStatus("c1", "ACTIVE");

        mvc.perform(post("/api/operator/companies/c1/suspend").with(operator()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUSPENDED"));
        expectMyStatus("c1", "SUSPENDED");
    }

    @Test
    void theOperatorListsEveryCompanyByName() throws Exception {
        enrol("{\"companyId\":\"c1\",\"name\":\"Zed Farm\"}", operator()).andExpect(status().isOk());
        enrol("{\"companyId\":\"c2\",\"name\":\"Alpha Farm\"}", operator()).andExpect(status().isOk());

        mvc.perform(get("/api/operator/companies").with(operator()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].companyId").value("c2"))
                .andExpect(jsonPath("$[1].companyId").value("c1"));
    }

    @Test
    void enrollingTwiceIsRefused() throws Exception {
        String body = "{\"companyId\":\"c1\",\"name\":\"Blue Farm\"}";
        enrol(body, operator()).andExpect(status().isOk());

        enrol(body, operator())
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value("BUSINESS_ERROR"));
    }

    @Test
    void aCompanyNeedsAnIdAndAName() throws Exception {
        enrol("{\"companyId\":\" \"}", operator())
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.companyId").exists())
                .andExpect(jsonPath("$.fieldErrors.name").exists());
    }

    @Test
    void aCompanyUserCannotReachTheOperatorEndpoints() throws Exception {
        enrol("{\"companyId\":\"c1\",\"name\":\"Blue Farm\"}", companyUser("c1")).andExpect(status().isForbidden());
        mvc.perform(get("/api/operator/companies").with(companyUser("c1"))).andExpect(status().isForbidden());
        mvc.perform(post("/api/operator/companies/c1/switch-on").with(companyUser("c1")))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/operator/companies/c1/suspend").with(companyUser("c1")))
                .andExpect(status().isForbidden());
    }

    private ResultActions ask(String name, RequestPostProcessor login) throws Exception {
        return mvc.perform(post("/api/enrolment").with(login)
                .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"" + name + "\"}"));
    }

    private ResultActions decide(String companyId, String decision) throws Exception {
        return mvc.perform(post("/api/operator/companies/" + companyId + "/" + decision).with(operator()));
    }

    @Test
    void aCompanyAsksToEnrolAndTheOperatorApproves() throws Exception {
        ask("Blue Farm", companyUser("c1")).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REQUESTED"));
        expectMyStatus("c1", "REQUESTED");

        decide("c1", "approve").andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Blue Farm"))
                .andExpect(jsonPath("$.status").value("ENROLLED"));
        expectMyStatus("c1", "ENROLLED");
    }

    @Test
    void aSubCompanyAsksForItsParent() throws Exception {
        ask("Blue Farm", jwt().jwt(j -> j.claim("tenant_id", "branch").claim("parent_tenant_id", "c1"))
                .authorities(new SimpleGrantedAuthority("ROLE_Manager")))
                .andExpect(status().isOk());

        expectMyStatus("c1", "REQUESTED");
    }

    @Test
    void askingAgainWhileWaitingChangesNothing() throws Exception {
        ask("Blue Farm", companyUser("c1")).andExpect(status().isOk());

        ask("Other Name", companyUser("c1")).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REQUESTED"));

        mvc.perform(get("/api/operator/companies").with(operator()))
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].name").value("Blue Farm"));
    }

    @Test
    void aRejectedCompanyMayAskAgain() throws Exception {
        ask("Blue Farm", companyUser("c1")).andExpect(status().isOk());
        decide("c1", "reject").andExpect(status().isOk()).andExpect(jsonPath("$.status").value("REJECTED"));

        ask("Blue Farms", companyUser("c1")).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REQUESTED"));

        mvc.perform(get("/api/operator/companies").with(operator()))
                .andExpect(jsonPath("$[0].name").value("Blue Farms"));
    }

    @Test
    void anEnrolledOrSuspendedCompanyMayNotAsk() throws Exception {
        enrol("{\"companyId\":\"c1\",\"name\":\"Blue Farm\"}", operator()).andExpect(status().isOk());
        ask("Blue Farm", companyUser("c1")).andExpect(status().isBadRequest());

        decide("c1", "suspend").andExpect(status().isOk());
        ask("Blue Farm", companyUser("c1")).andExpect(status().isBadRequest());
        expectMyStatus("c1", "SUSPENDED");
    }

    @Test
    void aWaitingCompanyIsNotServedAsEnrolled() throws Exception {
        ask("Blue Farm", companyUser("c1")).andExpect(status().isOk());

        mvc.perform(get("/api/availability").with(companyUser("c1")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Your company is not enrolled with the warehouse"));
    }

    @Test
    void theOperatorCannotSwitchOnOrSuspendACompanyThatOnlyAsked() throws Exception {
        ask("Blue Farm", companyUser("c1")).andExpect(status().isOk());
        decide("c1", "switch-on").andExpect(status().isBadRequest());
        decide("c1", "suspend").andExpect(status().isBadRequest());

        decide("c1", "reject").andExpect(status().isOk());
        decide("c1", "switch-on").andExpect(status().isBadRequest());
        decide("c1", "approve").andExpect(status().isBadRequest());
        expectMyStatus("c1", "REJECTED");
    }

    @Test
    void theOperatorMayEnrolACompanyThatAsked() throws Exception {
        ask("Blue Farm", companyUser("c1")).andExpect(status().isOk());

        enrol("{\"companyId\":\"c1\",\"name\":\"Blue Farm\"}", operator())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ENROLLED"));
    }

    @Test
    void onlyAdminsAndManagersAsk() throws Exception {
        ask("Blue Farm", jwt().jwt(j -> j.claim("tenant_id", "c1"))
                .authorities(new SimpleGrantedAuthority("ROLE_Operator")))
                .andExpect(status().isForbidden());
        decide("c1", "approve").andExpect(status().isBadRequest());
        mvc.perform(post("/api/operator/companies/c1/approve").with(companyUser("c1")))
                .andExpect(status().isForbidden());
    }

    @Test
    void twoUsersOfACompanyAskingAtOnceMakeOneRequest() throws Exception {
        java.util.concurrent.Callable<Integer> asking = () -> ask("Blue Farm", companyUser("c1"))
                .andReturn().getResponse().getStatus();
        try (var pool = java.util.concurrent.Executors.newFixedThreadPool(8)) {
            for (var answer : pool.invokeAll(java.util.Collections.nCopies(8, asking))) {
                org.assertj.core.api.Assertions.assertThat(answer.get()).isEqualTo(200);
            }
        }
        org.assertj.core.api.Assertions.assertThat(
                jdbc.queryForObject("select count(*) from warehouse.companies", Integer.class)).isEqualTo(1);
    }
}
