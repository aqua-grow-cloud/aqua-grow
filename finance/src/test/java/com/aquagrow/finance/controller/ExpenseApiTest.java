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
import org.springframework.mock.web.MockMultipartFile;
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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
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
        jdbc.update("delete from finance.payments");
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
                .andExpect(jsonPath("$.expense.status").value("UNPAID"))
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

    private static String payment(String amount) {
        return "{\"date\":\"2026-01-06\",\"method\":\"UPI\",\"amount\":%s}".formatted(amount);
    }

    private static String correction(String amount) {
        return "{\"expense\":%s,\"reason\":\"Wrong bill\"}".formatted(feed("2026-01-05", amount));
    }

    @Test
    void anExpenseIsPaidCorrectedAndCancelled() throws Exception {
        String id = enter("t1", "2026-01-05", "100");
        String paid = mvc.perform(keyed(post("/api/expenses/{id}/payments", id).with(manager("t1")), payment("60")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.expense.status").value("PART_PAID"))
                .andExpect(jsonPath("$.payments[0].method").value("UPI"))
                .andReturn().getResponse().getContentAsString();
        String corrected = mvc.perform(keyed(post("/api/expenses/{id}/correct", id).with(manager("t1")),
                        correction("90")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.expense.due").value(30))
                .andExpect(jsonPath("$.history.length()").value(3))
                .andExpect(jsonPath("$.history[1].reason").value("Wrong bill"))
                .andReturn().getResponse().getContentAsString();
        String fixed = JsonPath.read(corrected, "$.expense.id");
        String paymentId = JsonPath.read(paid, "$.payments[0].id");
        mvc.perform(keyed(post("/api/payments/{id}/reverse", paymentId).with(manager("t1")), "{\"reason\":\"x\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.expense.id").value(fixed))
                .andExpect(jsonPath("$.expense.status").value("UNPAID"));
        mvc.perform(keyed(post("/api/expenses/{id}/cancel", fixed).with(manager("t1")), "{\"reason\":\"x\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.expense.status").value("CANCELLED"));

        mvc.perform(get("/api/expenses").with(manager("t1"))).andExpect(jsonPath("$.total").value(0));
        mvc.perform(get("/api/expenses?status=CANCELLED").with(manager("t1"))).andExpect(jsonPath("$.total").value(2));
    }

    @Test
    void aRepeatedPaymentIsMadeOnce() throws Exception {
        String id = enter("t1", "2026-01-05", "100");
        for (int i = 0; i < 2; i++) {
            mvc.perform(post("/api/expenses/{id}/payments", id).with(manager("t1")).header("Idempotency-Key", "k")
                            .contentType(MediaType.APPLICATION_JSON).content(payment("60")))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.expense.due").value(40));
        }
    }

    @Test
    void aCopiedExpenseIsReviewed() throws Exception {
        String id = enter("t1", "2026-01-05", "100");
        jdbc.update("update finance.expenses set needs_review = true, legacy_macro = 'tavudu'");
        mvc.perform(get("/api/expenses?needsReview=true").with(manager("t1")))
                .andExpect(jsonPath("$.items[0].legacyMacro").value("tavudu"));

        mvc.perform(keyed(put("/api/expenses/{id}/review", id).with(manager("t1")), "{\"type\":\"SEED\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.expense.type").value("SEED"))
                .andExpect(jsonPath("$.expense.needsReview").value(false));
    }

    @Test
    void anotherTenantsExpenseCannotBeChanged() throws Exception {
        String id = enter("t1", "2026-01-05", "100");
        String paid = mvc.perform(keyed(post("/api/expenses/{id}/payments", id).with(manager("t1")), payment("60")))
                .andReturn().getResponse().getContentAsString();
        String paymentId = JsonPath.read(paid, "$.payments[0].id");
        jdbc.update("update finance.expenses set needs_review = true");

        mvc.perform(keyed(post("/api/expenses/{id}/payments", id).with(manager("t2")), payment("1")))
                .andExpect(status().isNotFound());
        mvc.perform(keyed(post("/api/expenses/{id}/correct", id).with(manager("t2")), correction("90")))
                .andExpect(status().isNotFound());
        mvc.perform(keyed(post("/api/expenses/{id}/cancel", id).with(manager("t2")), "{\"reason\":\"x\"}"))
                .andExpect(status().isNotFound());
        mvc.perform(keyed(put("/api/expenses/{id}/review", id).with(manager("t2")), "{\"type\":\"SEED\"}"))
                .andExpect(status().isNotFound());
        mvc.perform(keyed(post("/api/payments/{id}/reverse", paymentId).with(manager("t2")), "{\"reason\":\"x\"}"))
                .andExpect(status().isNotFound());

        mvc.perform(get("/api/expenses/{id}", id).with(manager("t1")))
                .andExpect(jsonPath("$.expense.due").value(40))
                .andExpect(jsonPath("$.payments.length()").value(1));
    }

    private static MockMultipartFile file(byte[] content) {
        return new MockMultipartFile("file", "expenses.csv", "text/csv", content);
    }

    @Test
    void expensesAreExportedAndImportedOnce() throws Exception {
        enter("t1", "2026-01-05", "100");
        var exported = mvc.perform(get("/api/expenses/export").with(manager("t1")))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", "text/csv;charset=UTF-8"))
                .andExpect(header().string("Content-Disposition", containsString("expenses.csv")))
                .andReturn().getResponse().getContentAsByteArray();

        for (int i = 0; i < 2; i++) {
            mvc.perform(multipart("/api/expenses/import").file(file(exported)).with(manager("t2"))
                            .header("Idempotency-Key", "k"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.imported").value(1));
        }

        mvc.perform(get("/api/expenses/summary").with(manager("t2"))).andExpect(jsonPath("$.spent").value(100));
    }

    /** Excel's plain CSV is not UTF-8; reading it as such would quietly damage names. */
    @Test
    void aFileInAnotherEncodingIsRefused() throws Exception {
        mvc.perform(multipart("/api/expenses/import").file(file(new byte[] {'D', (byte) 0xE9, 't'}))
                        .with(manager("t1")).header("Idempotency-Key", "k"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(containsString("UTF-8")));
    }

    @Test
    void onlyManagersMayReadOrWrite() throws Exception {
        mvc.perform(get("/api/expenses").with(role("Operator", "t1"))).andExpect(status().isForbidden());
        mvc.perform(keyed(post("/api/expenses").with(role("Operator", "t1")), feed("2026-01-05", "1")))
                .andExpect(status().isForbidden());
    }
}
