package com.aquagrow.warehouse.controller;

import com.aquagrow.warehouse.support.PostgresContainerConfig;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.AfterEach;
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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.time.LocalDate;
import java.time.ZoneId;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The access endpoints through the whole application. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(PostgresContainerConfig.class)
class AccessApiTest {

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;

    private final LocalDate today = LocalDate.now(ZoneId.of("Africa/Johannesburg"));

    @BeforeEach
    void enrol() {
        clear();
        jdbc.update("insert into warehouse.companies (tenant_id, name, status, version) values "
                + "('c1', 'Blue Farm', 'ENROLLED', 0), ('c2', 'Green Farm', 'ACTIVE', 0)");
    }

    @AfterEach
    void clear() {
        jdbc.update("delete from warehouse.idempotency_keys");
        jdbc.update("delete from warehouse.feed_access");
        jdbc.update("delete from warehouse.companies");
    }

    private static RequestPostProcessor operator() {
        return jwt().jwt(j -> j.claim("tenant_id", "operator"))
                .authorities(new SimpleGrantedAuthority("ROLE_warehouse-admin"));
    }

    private static RequestPostProcessor system() {
        return jwt().jwt(j -> j.subject("api"))
                .authorities(new SimpleGrantedAuthority("ROLE_warehouse-system"));
    }

    private static RequestPostProcessor user(String accountId, String companyId) {
        return jwt().jwt(j -> {
            j.claim("tenant_id", accountId);
            if (!accountId.equals(companyId)) {
                j.claim("parent_tenant_id", companyId);
            }
        }).authorities(new SimpleGrantedAuthority("ROLE_Admin"));
    }

    private String body(String batchId) {
        return """
                {"batchId":"%s","batchName":"Batch 1","pondNames":["Pond A"],"feedTypes":["Grower 3mm"],
                 "expectedKgPerDay":120,"validFrom":"%s","validTo":"%s"}""".formatted(batchId, today,
                today.plusDays(30));
    }

    private ResultActions ask(RequestPostProcessor login, String key, String body) throws Exception {
        MockHttpServletRequestBuilder request = post("/api/access-requests").with(login)
                .contentType(MediaType.APPLICATION_JSON).content(body);
        return mvc.perform(key == null ? request : request.header("Idempotency-Key", key));
    }

    private String asked(RequestPostProcessor login, String batchId) throws Exception {
        return JsonPath.read(ask(login, batchId + "-key", body(batchId)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(), "$.id");
    }

    private ResultActions approve(String id) throws Exception {
        return mvc.perform(post("/api/operator/access-requests/" + id + "/approve").with(operator())
                .contentType(MediaType.APPLICATION_JSON).content("""
                        {"feedTypes":["Grower 3mm"],"maxKgPerDay":100,"validFrom":"%s","validTo":"%s"}"""
                        .formatted(today, today.plusDays(10))));
    }

    private int count() {
        return jdbc.queryForObject("select count(*) from warehouse.feed_access", Integer.class);
    }

    @Test
    void aRequestRepeatedWithItsKeyIsMadeOnce() throws Exception {
        String first = ask(user("c1", "c1"), "k1", body("batch-1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.companyId").value("c1"))
                .andExpect(jsonPath("$.accountId").value("c1"))
                .andReturn().getResponse().getContentAsString();

        String again = ask(user("c1", "c1"), "k1", body("batch-1"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();

        assertThat(JsonPath.<String>read(again, "$.id")).isEqualTo(JsonPath.read(first, "$.id"));
        assertThat(count()).isOne();
        ask(user("c1", "c1"), "k1", body("batch-2")).andExpect(status().isUnprocessableContent());
        // Another account of the company cannot pick up the first account's result with its key
        ask(user("c1-north", "c1"), "k1", body("batch-1")).andExpect(status().isUnprocessableContent());
        assertThat(count()).isOne();
    }

    @Test
    void aRequestNeedsAKeyAndAValidBody() throws Exception {
        ask(user("c1", "c1"), null, body("batch-1")).andExpect(status().isBadRequest());
        ask(user("c1", "c1"), "k1", "{\"batchId\":\" \",\"feedTypes\":[]}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.batchId").exists())
                .andExpect(jsonPath("$.fieldErrors.feedTypes").exists());
        assertThat(count()).isZero();
    }

    @Test
    void anUnenrolledCompanyIsRefused() throws Exception {
        ask(user("c9", "c9"), "k1", body("batch-1"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Your company is not enrolled with the warehouse"));
    }

    @Test
    void theAccountCollectsATokenThatNoOtherResponseShows() throws Exception {
        String id = asked(user("c1", "c1"), "batch-1");
        mvc.perform(post("/api/access-requests/" + id + "/token").with(user("c1", "c1")))
                .andExpect(status().isBadRequest());

        String approved = approve(id)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("APPROVED"))
                .andExpect(jsonPath("$.maxKgPerDay").value(100))
                .andReturn().getResponse().getContentAsString();

        String token = JsonPath.read(mvc.perform(post("/api/access-requests/" + id + "/token")
                        .with(user("c1", "c1")))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andReturn().getResponse().getContentAsString(), "$.token");
        String hash = jdbc.queryForObject("select token_hash from warehouse.feed_access", String.class);

        String mine = mvc.perform(get("/api/access-requests/mine").with(user("c1", "c1")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].tokenIssued").value(true))
                .andReturn().getResponse().getContentAsString();
        String all = mvc.perform(get("/api/operator/access-requests").with(operator()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].companyName").value("Blue Farm"))
                .andReturn().getResponse().getContentAsString();
        String revoked = mvc.perform(post("/api/operator/access-requests/" + id + "/revoke").with(operator()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REVOKED"))
                .andReturn().getResponse().getContentAsString();

        for (String json : new String[] {approved, mine, all, revoked}) {
            assertThat(json).doesNotContain(token).doesNotContain(hash).doesNotContain("tokenHash");
        }
    }

    @Test
    void anotherAccountOrCompanyGetsNoToken() throws Exception {
        String id = asked(user("c1", "c1"), "batch-1");
        approve(id).andExpect(status().isOk());

        mvc.perform(post("/api/access-requests/" + id + "/token").with(user("c1-north", "c1")))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/access-requests/" + id + "/token").with(user("c2", "c2")))
                .andExpect(status().isNotFound());
        mvc.perform(post("/api/access-requests/" + id + "/close").with(user("c2", "c2")))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/access-requests/mine").with(user("c2", "c2")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
        // A branch sees its company's requests
        mvc.perform(get("/api/access-requests/mine").with(user("c1-north", "c1")))
                .andExpect(jsonPath("$[0].id").value(id));
    }

    @Test
    void theAccountClosesItsAccess() throws Exception {
        String id = asked(user("c1", "c1"), "batch-1");

        mvc.perform(post("/api/access-requests/" + id + "/close").with(user("c1", "c1")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CLOSED"));
    }

    @Test
    void theOperatorRejectsAndFiltersByStatus() throws Exception {
        String rejected = asked(user("c1", "c1"), "batch-1");
        String pending = asked(user("c2", "c2"), "batch-1");

        mvc.perform(post("/api/operator/access-requests/" + rejected + "/reject").with(operator()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REJECTED"));
        mvc.perform(get("/api/operator/access-requests").param("status", "PENDING").with(operator()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(pending))
                .andExpect(jsonPath("$[0].companyName").value("Green Farm"));
    }

    @Test
    void onlyTheOperatorDecides() throws Exception {
        String id = asked(user("c1", "c1"), "batch-1");

        mvc.perform(get("/api/operator/access-requests").with(user("c1", "c1"))).andExpect(status().isForbidden());
        for (String action : new String[] {"approve", "reject", "revoke"}) {
            mvc.perform(post("/api/operator/access-requests/" + id + "/" + action).with(user("c1", "c1"))
                            .contentType(MediaType.APPLICATION_JSON).content("{}"))
                    .andExpect(status().isForbidden());
            mvc.perform(post("/api/operator/access-requests/" + id + "/" + action).with(system())
                            .contentType(MediaType.APPLICATION_JSON).content("{}"))
                    .andExpect(status().isForbidden());
        }
        mvc.perform(post("/api/access-requests/" + id + "/token").with(system())).andExpect(status().isForbidden());
        assertThat(jdbc.queryForObject("select status from warehouse.feed_access", String.class))
                .isEqualTo("PENDING");
    }
}
