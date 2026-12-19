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

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Draws, returns, availability, reservations and the system endpoints through the whole application. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(PostgresContainerConfig.class)
class DrawApiTest {

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;

    private final LocalDate today = LocalDate.now(ZoneId.of("Africa/Johannesburg"));

    private String accessId;
    private String token;

    @BeforeEach
    void setUp() throws Exception {
        clear();
        jdbc.update("insert into warehouse.companies (tenant_id, name, status, version) values "
                + "('c1', 'Blue Farm', 'ACTIVE', 0), ('c2', 'Green Farm', 'ACTIVE', 0)");
        jdbc.update("insert into warehouse.stock_items (id, tenant_id, feed_type, feed_key, on_hand_kg, "
                + "selling_price, version) values ('item-g', 'operator', 'Grower', 'grower', 100, 2.50, 0)");
        accessId = JsonPath.read(mvc.perform(post("/api/access-requests").with(user("c1", "c1"))
                .header("Idempotency-Key", "ask-1").contentType(MediaType.APPLICATION_JSON).content("""
                        {"batchId":"batch-1","batchName":"Batch 1","pondNames":["Pond A"],"feedTypes":["Grower"],
                         "expectedKgPerDay":120,"validFrom":"%s","validTo":"%s"}""".formatted(today.minusDays(5),
                        today.plusDays(5))))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(), "$.id");
        mvc.perform(post("/api/operator/access-requests/" + accessId + "/approve").with(operator())
                        .contentType(MediaType.APPLICATION_JSON).content("""
                                {"feedTypes":["Grower"],"maxKgPerDay":120,"validFrom":"%s","validTo":"%s"}"""
                                .formatted(today.minusDays(5), today.plusDays(5))))
                .andExpect(status().isOk());
        token = JsonPath.read(mvc.perform(post("/api/access-requests/" + accessId + "/token")
                .with(user("c1", "c1"))).andReturn().getResponse().getContentAsString(), "$.token");
    }

    @AfterEach
    void clear() {
        for (String table : List.of("feed_issues", "reservations", "idempotency_keys", "company_prices",
                "stock_movements", "stock_items", "feed_access", "companies")) {
            jdbc.update("delete from warehouse." + table);
        }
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

    private String drawBody(double kg) {
        return """
                {"accessId":"%s","feedType":"Grower","lines":[{"feedingDate":"%s","kg":%s}]}"""
                .formatted(accessId, today, kg);
    }

    private ResultActions draw(RequestPostProcessor login, String key, String feedToken, String body)
            throws Exception {
        MockHttpServletRequestBuilder request = post("/api/draws").with(login)
                .contentType(MediaType.APPLICATION_JSON).content(body);
        if (key != null) {
            request.header("Idempotency-Key", key);
        }
        if (feedToken != null) {
            request.header("X-Feed-Token", feedToken);
        }
        return mvc.perform(request);
    }

    private ResultActions giveBack(RequestPostProcessor login, String key, String issueId, double kg)
            throws Exception {
        return mvc.perform(post("/api/draws/" + issueId + "/returns").with(login).header("Idempotency-Key", key)
                .contentType(MediaType.APPLICATION_JSON).content("{\"kg\":" + kg + "}"));
    }

    private ResultActions cancel(RequestPostProcessor login, String companyId, String key) throws Exception {
        return mvc.perform(post("/api/system/draws/cancel").with(login).contentType(MediaType.APPLICATION_JSON)
                .content("{\"companyId\":\"%s\",\"key\":\"%s\"}".formatted(companyId, key)));
    }

    private String issued(String key, double kg) throws Exception {
        return JsonPath.read(draw(user("c1", "c1"), key, token, drawBody(kg)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(), "$.issues[0].issueId");
    }

    private BigDecimal onHand() {
        return jdbc.queryForObject("select on_hand_kg from warehouse.stock_items", BigDecimal.class);
    }

    private int issues() {
        return jdbc.queryForObject("select count(*) from warehouse.feed_issues", Integer.class);
    }

    @Test
    void aDrawRepeatedWithItsKeyIssuesOnce() throws Exception {
        String first = draw(user("c1", "c1"), "d-1", token, drawBody(10))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.issues[0].feedingDate").value(today.toString()))
                .andExpect(jsonPath("$.issues[0].kg").value(10))
                .andExpect(jsonPath("$.issues[0].pricePerKg").value(2.5))
                .andReturn().getResponse().getContentAsString();

        String again = draw(user("c1", "c1"), "d-1", token, drawBody(10))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();

        assertThat(again).isEqualTo(first);
        assertThat(issues()).isOne();
        assertThat(onHand()).isEqualByComparingTo("90");
        draw(user("c1", "c1"), "d-1", token, drawBody(11)).andExpect(status().isUnprocessableContent());
    }

    @Test
    void aDrawNeedsAKeyAValidTokenAndAFarmLogin() throws Exception {
        draw(user("c1", "c1"), null, token, drawBody(10)).andExpect(status().isBadRequest());
        draw(user("c1", "c1"), "d-1", null, drawBody(10))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("The feed token is not valid"));
        draw(user("c1", "c1"), "d-2", "guess", drawBody(10)).andExpect(status().isBadRequest());
        draw(user("c2", "c2"), "d-3", token, drawBody(10)).andExpect(status().isNotFound());
        draw(system(), "d-4", token, drawBody(10)).andExpect(status().isForbidden());
        draw(operator(), "d-5", token, drawBody(10)).andExpect(status().isBadRequest());

        assertThat(issues()).isZero();
    }

    @Test
    void aRefusalNamesOnlyWhatTheCompanyMayDraw() throws Exception {
        mvc.perform(put("/api/operator/reservations").with(operator()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"companyId\":\"c2\",\"feedType\":\"Grower\",\"kg\":70}"))
                .andExpect(status().isOk());

        String message = JsonPath.read(draw(user("c1", "c1"), "d-1", token, drawBody(31))
                .andExpect(status().isBadRequest()).andReturn().getResponse().getContentAsString(), "$.message");

        assertThat(message).contains("Not enough").contains("30 kg").doesNotContain("100").doesNotContain("70");
    }

    @Test
    void theAccountThatDrewReturnsFeedOncePerKey() throws Exception {
        String issueId = issued("d-1", 10);

        giveBack(user("c1", "c1"), "r-1", issueId, 4)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.issueId").value(issueId))
                .andExpect(jsonPath("$.kg").value(4))
                .andExpect(jsonPath("$.remainingKg").value(6));
        giveBack(user("c1", "c1"), "r-1", issueId, 4).andExpect(status().isOk());
        assertThat(onHand()).isEqualByComparingTo("94");

        // Another account of the company cannot use the key to read the result; another company finds nothing
        giveBack(user("c1-north", "c1"), "r-1", issueId, 4).andExpect(status().isBadRequest());
        giveBack(user("c2", "c2"), "r-1", issueId, 4).andExpect(status().isNotFound());
        giveBack(user("c1", "c1"), "r-2", issueId, 6.001).andExpect(status().isBadRequest());
    }

    @Test
    void aCompanySeesWhatIsAvailableToItAndNotTheStock() throws Exception {
        mvc.perform(put("/api/operator/reservations").with(operator()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"companyId\":\"c1\",\"feedType\":\"Grower\",\"kg\":60}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].companyName").value("Blue Farm"))
                .andExpect(jsonPath("$[0].reservedKg").value(60));

        String c2 = mvc.perform(get("/api/availability").with(user("c2", "c2")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].feedType").value("Grower"))
                .andExpect(jsonPath("$[0].availableKg").value(40))
                .andReturn().getResponse().getContentAsString();
        assertThat(c2).doesNotContain("100").doesNotContain("60").doesNotContain("c1");
        mvc.perform(get("/api/availability").with(user("c1-north", "c1")))
                .andExpect(jsonPath("$[0].availableKg").value(100));
        mvc.perform(get("/api/availability").with(user("c9", "c9"))).andExpect(status().isBadRequest());
    }

    @Test
    void onlyTheOperatorSeesAndSetsReservations() throws Exception {
        mvc.perform(get("/api/operator/reservations").with(user("c1", "c1"))).andExpect(status().isForbidden());
        mvc.perform(get("/api/operator/reservations").with(system())).andExpect(status().isForbidden());
        mvc.perform(put("/api/operator/reservations").with(user("c1", "c1")).contentType(MediaType.APPLICATION_JSON)
                .content("{\"companyId\":\"c1\",\"feedType\":\"Grower\",\"kg\":60}")).andExpect(status().isForbidden());
        mvc.perform(put("/api/operator/reservations").with(operator()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"companyId\":\"c1\",\"feedType\":\"Grower\",\"kg\":101}")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/operator/reservations").with(operator()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void theSystemCancelsADrawOnceAndItsKeyIsDeadAfterwards() throws Exception {
        String issueId = issued("d-1", 10);

        cancel(system(), "c1", "d-1")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.issues[0].issueId").value(issueId));
        cancel(system(), "c1", "d-1").andExpect(status().isOk());

        assertThat(onHand()).isEqualByComparingTo("100");
        draw(user("c1", "c1"), "d-1", token, drawBody(10)).andExpect(status().isConflict());
        cancel(system(), "c1", "d-late").andExpect(status().isOk()).andExpect(jsonPath("$.issues.length()").value(0));
        draw(user("c1", "c1"), "d-late", token, drawBody(10)).andExpect(status().isConflict());
        assertThat(onHand()).isEqualByComparingTo("100");
    }

    @Test
    void onlyTheSystemReachesTheSystemEndpoints() throws Exception {
        String issueId = issued("d-1", 10);

        for (RequestPostProcessor login : List.of(user("c1", "c1"), operator())) {
            cancel(login, "c1", "d-1").andExpect(status().isForbidden());
            mvc.perform(post("/api/system/draws/" + issueId + "/returns").with(login)
                    .header("Idempotency-Key", "r-1").contentType(MediaType.APPLICATION_JSON)
                    .content("{\"companyId\":\"c1\",\"kg\":1}")).andExpect(status().isForbidden());
            mvc.perform(post("/api/system/access/" + accessId + "/close").with(login)
                    .contentType(MediaType.APPLICATION_JSON).content("{\"companyId\":\"c1\"}"))
                    .andExpect(status().isForbidden());
        }
        assertThat(onHand()).isEqualByComparingTo("90");
    }

    @Test
    void theSystemReturnsFeedWithTheKeyACompanyReturnUsed() throws Exception {
        String issueId = issued("d-1", 10);
        giveBack(user("c1", "c1"), "r-1", issueId, 4).andExpect(status().isOk());

        // The api's recovery repeats the same return as itself: it is not made twice
        mvc.perform(post("/api/system/draws/" + issueId + "/returns").with(system())
                        .header("Idempotency-Key", "r-1").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"companyId\":\"c1\",\"kg\":4}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.remainingKg").value(6));
        mvc.perform(post("/api/system/draws/" + issueId + "/returns").with(system())
                        .header("Idempotency-Key", "r-2").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"companyId\":\"c1\",\"kg\":6}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.remainingKg").value(0));
        mvc.perform(post("/api/system/draws/" + issueId + "/returns").with(system())
                        .header("Idempotency-Key", "r-3").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"companyId\":\"c2\",\"kg\":1}"))
                .andExpect(status().isBadRequest());

        assertThat(onHand()).isEqualByComparingTo("100");
    }

    @Test
    void theSystemClosesAnAccessOfTheNamedCompanyOnly() throws Exception {
        mvc.perform(post("/api/system/access/" + accessId + "/close").with(system())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"companyId\":\"c2\"}"))
                .andExpect(status().isBadRequest());

        mvc.perform(post("/api/system/access/" + accessId + "/close").with(system())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"companyId\":\"c1\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CLOSED"));
        mvc.perform(post("/api/system/access/" + accessId + "/close").with(system())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"companyId\":\"c1\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CLOSED"));
        draw(user("c1", "c1"), "d-1", token, drawBody(10)).andExpect(status().isBadRequest());
    }
}
