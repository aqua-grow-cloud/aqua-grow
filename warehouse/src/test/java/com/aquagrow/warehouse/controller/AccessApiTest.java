package com.aquagrow.warehouse.controller;

import com.aquagrow.warehouse.support.Logins;
import com.aquagrow.warehouse.support.PostgresContainerConfig;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DuplicateKeyException;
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
import static org.assertj.core.api.Assertions.assertThatThrownBy;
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
        jdbc.update("delete from warehouse.feed_access_changes");
        jdbc.update("delete from warehouse.feed_access");
        jdbc.update("delete from warehouse.companies");
    }

    private static RequestPostProcessor operator() {
        return jwt().jwt(j -> j.claim("tenant_id", "operator"))
                .authorities(new SimpleGrantedAuthority("ROLE_warehouse-admin"));
    }

    private static RequestPostProcessor system() {
        return Logins.recovery();
    }

    private static RequestPostProcessor user(String accountId, String companyId) {
        return Logins.farmApp(accountId, companyId);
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

    /** What the farm reads about its only access. */
    private ResultActions mine() throws Exception {
        return mvc.perform(get("/api/access-requests/mine").with(user("c1", "c1"))).andExpect(status().isOk());
    }

    private void endOn(String accessId, LocalDate lastDay) {
        jdbc.update("update warehouse.feed_access set valid_to = ? where id = ?", lastDay, accessId);
    }

    private void insertWaitingChange(String id, String accessId) {
        jdbc.update("insert into warehouse.feed_access_changes (id, version, tenant_id, account_id, access_id, "
                + "asked_feed_types, asked_max_kg_per_day, asked_valid_to, status, created_at) "
                + "values (?, 0, 'c1', 'c1', ?, '{Grower 3mm}', 110, ?, 'PENDING', now())", id, accessId,
                today.plusDays(60));
    }

    @Test
    void anApprovedAccessSaysHowLongItCanBeUsedAndChanged() throws Exception {
        approve(asked(user("c1", "c1"), "batch-1")).andExpect(status().isOk());

        mine().andExpect(jsonPath("$[0].lateEntryUntil").value(today.plusDays(13).toString()))
                .andExpect(jsonPath("$[0].drawable").value(true))
                .andExpect(jsonPath("$[0].changeable").value(true))
                .andExpect(jsonPath("$[0].latestChange").isEmpty());
    }

    @Test
    void aPendingRequestIsNeitherDrawableNorChangeable() throws Exception {
        asked(user("c1", "c1"), "batch-1");

        mine().andExpect(jsonPath("$[0].lateEntryUntil").isEmpty())
                .andExpect(jsonPath("$[0].drawable").value(false))
                .andExpect(jsonPath("$[0].changeable").value(false));
    }

    @Test
    void anEndedAccessStaysDrawableDuringLateEntry() throws Exception {
        String id = asked(user("c1", "c1"), "batch-1");
        approve(id).andExpect(status().isOk());

        endOn(id, today.minusDays(1));
        mine().andExpect(jsonPath("$[0].expired").value(true))
                .andExpect(jsonPath("$[0].drawable").value(true))
                .andExpect(jsonPath("$[0].changeable").value(true));

        endOn(id, today.minusDays(4));
        mine().andExpect(jsonPath("$[0].expired").value(true))
                .andExpect(jsonPath("$[0].drawable").value(false))
                .andExpect(jsonPath("$[0].changeable").value(false));
    }

    @Test
    void aWaitingChangeKeepsAnEndedAccessChangeable() throws Exception {
        String id = asked(user("c1", "c1"), "batch-1");
        approve(id).andExpect(status().isOk());
        insertWaitingChange("change-1", id);
        endOn(id, today.minusDays(10));

        mine().andExpect(jsonPath("$[0].drawable").value(false))
                .andExpect(jsonPath("$[0].changeable").value(true))
                .andExpect(jsonPath("$[0].latestChange.status").value("PENDING"))
                .andExpect(jsonPath("$[0].latestChange.askedMaxKgPerDay").value(110))
                .andExpect(jsonPath("$[0].latestChange.currentMaxKgPerDay").value(100));
    }

    @Test
    void anAnswerStoredBeforeTheUpgradeIsStillReplayed() throws Exception {
        String id = asked(user("c1", "c1"), "batch-1");
        assertThat(jdbc.update("update warehouse.idempotency_keys set response = (response::jsonb - 'drawable' "
                + "- 'changeable' - 'lateEntryUntil' - 'latestChange')::text")).isOne();

        ask(user("c1", "c1"), "batch-1-key", body("batch-1")).andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(id));
    }

    @Test
    void onlyOneChangeMayWaitPerAccess() throws Exception {
        String id = asked(user("c1", "c1"), "batch-1");
        insertWaitingChange("change-1", id);

        assertThatThrownBy(() -> insertWaitingChange("change-2", id)).isInstanceOf(DuplicateKeyException.class);
    }

    private ResultActions askChange(RequestPostProcessor login, String key, String accessId) throws Exception {
        MockHttpServletRequestBuilder request = post("/api/access-requests/" + accessId + "/changes").with(login)
                .contentType(MediaType.APPLICATION_JSON).content("""
                        {"feedTypes":["Grower 3mm"],"maxKgPerDay":150,"validTo":"%s"}"""
                        .formatted(today.plusDays(60)));
        return mvc.perform(key == null ? request : request.header("Idempotency-Key", key));
    }

    private ResultActions decide(RequestPostProcessor login, String changeId, String decision) throws Exception {
        return mvc.perform(post("/api/operator/access-changes/" + changeId + "/" + decision).with(login)
                .contentType(MediaType.APPLICATION_JSON).content("""
                        {"feedTypes":["Grower 3mm"],"maxKgPerDay":140,"validTo":"%s"}"""
                        .formatted(today.plusDays(50))));
    }

    @Test
    void aChangeIsAskedOnceShownToBothSidesAndApproved() throws Exception {
        String id = asked(user("c1", "c1"), "batch-1");
        approve(id).andExpect(status().isOk());
        askChange(user("c1", "c1"), null, id).andExpect(status().isBadRequest());
        String change = JsonPath.read(askChange(user("c1", "c1"), "c-1", id).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andReturn().getResponse().getContentAsString(), "$.id");
        askChange(user("c1", "c1"), "c-1", id).andExpect(status().isOk()).andExpect(jsonPath("$.id").value(change));
        askChange(user("c1-north", "c1"), "c-1", id).andExpect(status().isUnprocessableContent());

        mine().andExpect(jsonPath("$[0].latestChange.id").value(change));
        mvc.perform(get("/api/operator/access-changes").param("status", "PENDING").with(operator()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].companyName").value("Blue Farm"))
                .andExpect(jsonPath("$[0].batchName").value("Batch 1"))
                .andExpect(jsonPath("$[0].pondNames[0]").value("Pond A"))
                .andExpect(jsonPath("$[0].currentMaxKgPerDay").value(100))
                .andExpect(jsonPath("$[0].askedMaxKgPerDay").value(150));

        decide(operator(), change, "approve").andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("APPROVED"))
                .andExpect(jsonPath("$.currentMaxKgPerDay").value(100))
                .andExpect(jsonPath("$.grantedMaxKgPerDay").value(140));
        mine().andExpect(jsonPath("$[0].maxKgPerDay").value(140))
                .andExpect(jsonPath("$[0].validTo").value(today.plusDays(50).toString()));
        decide(operator(), change, "decline").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("This change is no longer waiting: it was approved"));
    }

    @Test
    void onlyTheFarmAsksForAChangeAndOnlyTheOperatorDecides() throws Exception {
        String id = asked(user("c1", "c1"), "batch-1");
        approve(id).andExpect(status().isOk());

        askChange(operator(), "c-1", id).andExpect(status().isForbidden());
        String change = JsonPath.read(askChange(user("c1", "c1"), "c-1", id).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(), "$.id");
        mvc.perform(get("/api/operator/access-changes").with(user("c1", "c1"))).andExpect(status().isForbidden());
        decide(user("c1", "c1"), change, "approve").andExpect(status().isForbidden());
        decide(user("c1", "c1"), change, "decline").andExpect(status().isForbidden());
        decide(operator(), change, "decline").andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DECLINED"));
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
