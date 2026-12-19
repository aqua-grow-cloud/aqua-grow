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
}
