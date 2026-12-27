package com.aquagrow.finance.controller;

import com.aquagrow.finance.support.PostgresContainerConfig;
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
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.LocalDate;
import java.util.UUID;

import static com.aquagrow.finance.support.Logins.branchManager;
import static com.aquagrow.finance.support.Logins.manager;
import static com.aquagrow.finance.support.Logins.role;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The lease endpoints through the whole application. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(PostgresContainerConfig.class)
class LeaseApiTest {

    private static final int YEAR = LocalDate.now().getYear() + 1;

    private static final String REASON = "{\"end\":\"%d-03-31\",\"reason\":\"Sold\"}".formatted(YEAR);

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;

    @BeforeEach
    @AfterEach
    void clear() {
        for (String table : new String[] {"idempotency_keys", "lease_instalments", "lease_ponds", "leases",
                "payments", "expenses"}) {
            jdbc.update("delete from finance." + table);
        }
    }

    private static MockHttpServletRequestBuilder keyed(MockHttpServletRequestBuilder request, String key,
                                                       String body) {
        return request.header("Idempotency-Key", key).contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private static MockHttpServletRequestBuilder keyed(MockHttpServletRequestBuilder request, String body) {
        return keyed(request, UUID.randomUUID().toString(), body);
    }

    private static String lease(String total) {
        return """
                {"owner":"K. Rao","ponds":[{"id":"p1","name":"Pond 1"}],"acres":10.77,"ratePerAcre":110000,
                 "total":%s,"start":"%d-01-01","end":"%d-12-31","instalments":[
                 {"dueDate":"%d-01-01","amount":592350},
                 {"dueDate":"%d-07-01","amount":592350,"batchId":"b1","batchName":"818a"}]}"""
                .formatted(total, YEAR, YEAR, YEAR, YEAR);
    }

    private String confirm(String tenant) throws Exception {
        return mvc.perform(keyed(post("/api/leases").with(manager(tenant)), lease("1184700")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    }

    @Test
    void aLeaseIsConfirmedPaidCorrectedAndEnded() throws Exception {
        String made = confirm("t1");
        String id = JsonPath.read(made, "$.lease.id");
        String first = JsonPath.read(made, "$.lease.instalments[0].id");
        String expense = JsonPath.read(made, "$.lease.instalments[0].expense.id");

        mvc.perform(keyed(post("/api/expenses/{id}/payments", expense).with(manager("t1")),
                "{\"date\":\"2026-01-06\",\"method\":\"UPI\",\"amount\":592350}")).andExpect(status().isOk());
        mvc.perform(get("/api/leases").with(manager("t1")))
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].settled").value(592350))
                .andExpect(jsonPath("$[0].due").value(592350))
                .andExpect(jsonPath("$[0].ponds[0].name").value("Pond 1"));
        mvc.perform(keyed(post("/api/lease-instalments/{id}/correct", first).with(manager("t1")),
                        "{\"expenseId\":\"%s\",\"instalment\":{\"dueDate\":\"%d-01-02\",\"amount\":600000},\"reason\":\"x\"}"
                                .formatted(expense, YEAR)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(1192350));
        mvc.perform(keyed(post("/api/expenses/{id}/cancel", expense).with(manager("t1")), "{\"reason\":\"x\"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(keyed(post("/api/leases/{id}/end", id).with(manager("t1")), REASON.replace("03-31", "01-01")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(containsString("partly paid")));
        mvc.perform(keyed(post("/api/leases/{id}/end", id).with(manager("t1")), REASON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(600000))
                .andExpect(jsonPath("$.instalments[1].expense.status").value("CANCELLED"));
    }

    @Test
    void aRepeatedConfirmMakesOneLease() throws Exception {
        String key = UUID.randomUUID().toString();
        String first = mvc.perform(keyed(post("/api/leases").with(manager("t1")), key, lease("1184700")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String again = mvc.perform(keyed(post("/api/leases").with(manager("t1")), key, lease("1184700")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();

        assertThat(again).isEqualTo(first);
        assertThat(jdbc.queryForObject("select count(*) from finance.leases", Integer.class)).isOne();
        assertThat(jdbc.queryForObject("select count(*) from finance.expenses", Integer.class)).isEqualTo(2);
    }

    /** What the lease form offers to replace: copied expenses, not the instalments of leases. */
    @Test
    void theExpenseListCanBeLimitedToASource() throws Exception {
        confirm("t1");

        mvc.perform(get("/api/expenses?type=LEASE").with(manager("t1"))).andExpect(jsonPath("$.total").value(2));
        mvc.perform(get("/api/expenses?type=LEASE&source=IMPORT").with(manager("t1")))
                .andExpect(jsonPath("$.total").value(0));
    }

    @Test
    void wrongLeasesAreRefusedWithAMessage() throws Exception {
        mvc.perform(keyed(post("/api/leases").with(manager("t1")), lease("1184701")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(containsString("Instalments must add up to the total")));
        mvc.perform(keyed(post("/api/leases").with(manager("t1")), "{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.owner").exists())
                .andExpect(jsonPath("$.fieldErrors.instalments").exists());
        mvc.perform(keyed(post("/api/leases").with(manager("t1")), lease("1184700").replace("{\"id\":\"p1\",\"name\":\"Pond 1\"}", "null")))
                .andExpect(status().isBadRequest());
    }

    @Test
    void anotherFarmsLeaseIsNotFoundAndOthersMayNotLook() throws Exception {
        String made = confirm("t1");
        String id = JsonPath.read(made, "$.lease.id");
        String first = JsonPath.read(made, "$.lease.instalments[0].id");

        for (var other : new org.springframework.test.web.servlet.request.RequestPostProcessor[] {
                manager("t2"), branchManager("b1", "t1")}) {
            mvc.perform(get("/api/leases").with(other)).andExpect(jsonPath("$.length()").value(0));
            mvc.perform(get("/api/leases/{id}", id).with(other)).andExpect(status().isNotFound());
            mvc.perform(keyed(post("/api/leases/{id}/end", id).with(other), REASON)).andExpect(status().isNotFound());
            mvc.perform(keyed(post("/api/lease-instalments/{id}/correct", first).with(other),
                            "{\"expenseId\":\"e\",\"instalment\":{\"dueDate\":\"2027-01-02\",\"amount\":1},\"reason\":\"x\"}"))
                    .andExpect(status().isNotFound());
        }
        mvc.perform(get("/api/leases").with(role("Operator", "t1"))).andExpect(status().isForbidden());
        mvc.perform(get("/api/leases")).andExpect(status().isUnauthorized());
    }
}
