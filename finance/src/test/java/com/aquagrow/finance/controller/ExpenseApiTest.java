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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The expense endpoints through the whole application. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(PostgresContainerConfig.class)
class ExpenseApiTest {

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;

    @BeforeEach
    @AfterEach
    void clear() {
        jdbc.update("delete from finance.idempotency_keys");
        jdbc.update("delete from finance.expenses");
    }

    private static MockHttpServletRequestBuilder keyed(MockHttpServletRequestBuilder request, String body) {
        return request.header("Idempotency-Key", UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private static String feed(String date, String amount) {
        return "{\"date\":\"%s\",\"type\":\"FEED\",\"amount\":%s,\"description\":\"Bags\"}".formatted(date, amount);
    }

    private String enter(String tenant, String date, String amount) throws Exception {
        return JsonPath.read(mvc.perform(keyed(post("/api/expenses").with(manager(tenant)), feed(date, amount)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(), "$.id");
    }

    @Test
    void anExpenseIsEnteredListedAndRead() throws Exception {
        String id = enter("t1", "2026-01-05", "59500.50");

        mvc.perform(get("/api/expenses/{id}", id).with(manager("t1")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.expense.amount").value(59500.5))
                .andExpect(jsonPath("$.expense.due").value(59500.5))
                .andExpect(jsonPath("$.expense.createdBy").value("ravi"));
        mvc.perform(get("/api/expenses?from=2026-01-01&to=2026-01-31&type=FEED").with(manager("t1")))
                .andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.items[0].id").value(id));
        mvc.perform(get("/api/expenses/summary?from=2026-01-01&to=2026-01-31").with(manager("t1")))
                .andExpect(jsonPath("$.spent").value(59500.5));
        mvc.perform(get("/api/expenses/entries?from=2026-01-01&to=2026-01-31").with(manager("t1")))
                .andExpect(jsonPath("$[0].id").value(id));
    }

    @Test
    void theListIsNewestFirstFilteredAndPaged() throws Exception {
        String january = enter("t1", "2026-01-05", "1");
        String march = enter("t1", "2026-03-05", "3");
        String february = enter("t1", "2026-02-05", "2");

        mvc.perform(get("/api/expenses?size=2").with(manager("t1")))
                .andExpect(jsonPath("$.total").value(3))
                .andExpect(jsonPath("$.items.length()").value(2))
                .andExpect(jsonPath("$.items[0].id").value(march))
                .andExpect(jsonPath("$.items[1].id").value(february));
        mvc.perform(get("/api/expenses?size=2&page=1").with(manager("t1")))
                .andExpect(jsonPath("$.items[0].id").value(january));
        mvc.perform(get("/api/expenses?type=SEED").with(manager("t1"))).andExpect(jsonPath("$.total").value(0));
        mvc.perform(get("/api/expenses?batchId=b1").with(manager("t1"))).andExpect(jsonPath("$.total").value(0));
        mvc.perform(get("/api/expenses?needsReview=true").with(manager("t1")))
                .andExpect(jsonPath("$.total").value(0));
        mvc.perform(get("/api/expenses?size=0").with(manager("t1"))).andExpect(status().isBadRequest());
        mvc.perform(get("/api/expenses?size=201").with(manager("t1"))).andExpect(status().isBadRequest());
        mvc.perform(get("/api/expenses?page=-1").with(manager("t1"))).andExpect(status().isBadRequest());
    }

    @Test
    void anotherTenantsExpenseIsNotFoundAndInNoListOrTotal() throws Exception {
        String id = enter("t1", "2026-01-05", "100");

        for (var other : new org.springframework.test.web.servlet.request.RequestPostProcessor[] {
                manager("t2"), branchManager("b1", "t1")}) {
            mvc.perform(get("/api/expenses/{id}", id).with(other))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.message").value("Not found"));
            mvc.perform(get("/api/expenses").with(other)).andExpect(jsonPath("$.total").value(0));
            mvc.perform(get("/api/expenses/entries").with(other)).andExpect(jsonPath("$.length()").value(0));
            mvc.perform(get("/api/expenses/summary").with(other)).andExpect(jsonPath("$.spent").value(0));
        }
        mvc.perform(get("/api/expenses/{id}", "nowhere").with(manager("t1")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Not found"));
    }

    @Test
    void aRepeatedClickRecordsOnce() throws Exception {
        String key = UUID.randomUUID().toString();
        String first = mvc.perform(post("/api/expenses").with(manager("t1")).header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON).content(feed("2026-01-05", "100")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String again = mvc.perform(post("/api/expenses").with(manager("t1")).header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON).content(feed("2026-01-05", "100")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();

        assertThat(again).isEqualTo(first);
        assertThat(jdbc.queryForObject("select count(*) from finance.expenses", Integer.class)).isOne();
        mvc.perform(post("/api/expenses").with(manager("t1")).header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON).content(feed("2026-01-05", "200")))
                .andExpect(status().isUnprocessableContent());
    }

    @Test
    void badRequestsAreRefusedWithAMessage() throws Exception {
        mvc.perform(post("/api/expenses").with(manager("t1")).contentType(MediaType.APPLICATION_JSON)
                .content(feed("2026-01-05", "100"))).andExpect(status().isBadRequest());
        mvc.perform(keyed(post("/api/expenses").with(manager("t1")), "{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.date").exists())
                .andExpect(jsonPath("$.fieldErrors.type").exists())
                .andExpect(jsonPath("$.fieldErrors.amount").exists());
        mvc.perform(keyed(post("/api/expenses").with(manager("t1")), feed("2026-01-05", "10.005")))
                .andExpect(status().isBadRequest());
        mvc.perform(keyed(post("/api/expenses").with(manager("t1")), feed(LocalDate.now().plusDays(2).toString(), "1")))
                .andExpect(status().isBadRequest());
    }

    @Test
    void onlyManagersMayReadOrWrite() throws Exception {
        mvc.perform(get("/api/expenses").with(role("Operator", "t1"))).andExpect(status().isForbidden());
        mvc.perform(keyed(post("/api/expenses").with(role("Operator", "t1")), feed("2026-01-05", "1")))
                .andExpect(status().isForbidden());
    }
}
