package com.aquagrow.finance.controller;

import com.aquagrow.finance.contract.HarvestSale;
import com.aquagrow.finance.service.FarmSales;
import com.aquagrow.finance.support.FakeHarvestSales;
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
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.math.BigDecimal;
import java.util.UUID;

import static com.aquagrow.finance.support.FakeHarvestSales.sale;
import static com.aquagrow.finance.support.Logins.branchManager;
import static com.aquagrow.finance.support.Logins.manager;
import static com.aquagrow.finance.support.Logins.role;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The sale endpoints through the whole application, with the farm's harvests held in memory. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(PostgresContainerConfig.class)
class SaleApiTest {

    private static final String UNREADABLE = "Income cannot be read right now. Try again in a minute.";

    @Autowired MockMvc mvc;
    @Autowired FarmSales farmSales;
    @Autowired JdbcTemplate jdbc;

    private final FakeHarvestSales farm = new FakeHarvestSales();

    @BeforeEach
    void connect() {
        farmSales.connect(farm);
    }

    @BeforeEach
    @AfterEach
    void clear() {
        jdbc.update("delete from finance.idempotency_keys");
        jdbc.update("delete from finance.sale_payments");
    }

    @AfterEach
    void disconnect() {
        farmSales.connect(null);
    }

    @Test
    void salesAreNewestFirstFilteredAndPaged() throws Exception {
        farm.add("t1", sale("january", "2026-01-05", "Alimama Traders", "100.50"),
                sale("march", "2026-03-05", "Blue Fish Co", "300"),
                sale("february", "2026-02-05", "ALI Exports", "200"));

        mvc.perform(get("/api/sales?size=2").with(manager("t1")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(3))
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(2))
                .andExpect(jsonPath("$.totals.sold").value(600.5))
                .andExpect(jsonPath("$.items.length()").value(2))
                .andExpect(jsonPath("$.items[0].id").value("march"))
                .andExpect(jsonPath("$.items[0].date").value("2026-03-05"))
                .andExpect(jsonPath("$.items[0].buyer").value("Blue Fish Co"))
                .andExpect(jsonPath("$.items[0].batchId").value("b1"))
                .andExpect(jsonPath("$.items[0].pondId").value("p1"))
                .andExpect(jsonPath("$.items[0].weightKg").value(100.0))
                .andExpect(jsonPath("$.items[0].amount").value(300.0))
                .andExpect(jsonPath("$.items[1].id").value("february"));
        mvc.perform(get("/api/sales?size=2&page=1").with(manager("t1")))
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].id").value("january"));
        mvc.perform(get("/api/sales?buyer=ali").with(manager("t1")))
                .andExpect(jsonPath("$.total").value(2))
                .andExpect(jsonPath("$.totals.sold").value(300.5))
                .andExpect(jsonPath("$.items[1].buyer").value("Alimama Traders"));
        mvc.perform(get("/api/sales?from=2026-02-05&to=2026-03-04&batchId=b1").with(manager("t1")))
                .andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.items[0].id").value("february"));
        mvc.perform(get("/api/sales?batchId=b2").with(manager("t1"))).andExpect(jsonPath("$.total").value(0));
        mvc.perform(get("/api/sales/entries?from=2026-02-01&to=2026-03-31").with(manager("t1")))
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].id").value("march"));
        mvc.perform(get("/api/sales?size=0").with(manager("t1")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("A page has 1 to 200 sales"));
        mvc.perform(get("/api/sales?size=201").with(manager("t1"))).andExpect(status().isBadRequest());
        mvc.perform(get("/api/sales?page=-1").with(manager("t1"))).andExpect(status().isBadRequest());
    }

    @Test
    void aHarvestWithoutBuyerBatchValueOrDateIsListedLast() throws Exception {
        farm.add("t1", new HarvestSale("bare", null, null, null, null, null, new BigDecimal("0.00")),
                sale("dated", "2026-01-05", "Blue Fish Co", "100"));

        mvc.perform(get("/api/sales").with(manager("t1")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(2))
                .andExpect(jsonPath("$.totals.sold").value(100.0))
                .andExpect(jsonPath("$.items[1].id").value("bare"))
                .andExpect(jsonPath("$.items[1].amount").value(0.0));
        mvc.perform(get("/api/sales?from=2026-01-01").with(manager("t1"))).andExpect(jsonPath("$.total").value(1));
        mvc.perform(get("/api/sales?to=2026-12-31").with(manager("t1"))).andExpect(jsonPath("$.total").value(1));
        mvc.perform(get("/api/sales?buyer=blue").with(manager("t1"))).andExpect(jsonPath("$.total").value(1));
        mvc.perform(get("/api/sales?buyer= ").with(manager("t1"))).andExpect(jsonPath("$.total").value(2));
        mvc.perform(get("/api/sales/entries").with(manager("t1"))).andExpect(jsonPath("$[1].id").value("bare"));
        mvc.perform(get("/api/sales/entries?from=2026-01-01").with(manager("t1")))
                .andExpect(jsonPath("$.length()").value(1));
    }

    @Test
    void anotherCompanySeesNothing() throws Exception {
        farm.add("t1", sale("h1", "2026-01-05", "Blue Fish Co", "100"));

        for (var other : new RequestPostProcessor[] {manager("t2"), branchManager("b1", "t1")}) {
            mvc.perform(get("/api/sales").with(other))
                    .andExpect(jsonPath("$.total").value(0))
                    .andExpect(jsonPath("$.totals.sold").value(0.0))
                    .andExpect(content().string(containsString("\"sold\":0.00,\"paid\":0.00,\"owed\":0.00")));
            mvc.perform(get("/api/sales/entries").with(other)).andExpect(jsonPath("$.length()").value(0));
        }
    }

    private static MockHttpServletRequestBuilder keyed(String key, String path, String body) {
        return post(path).header("Idempotency-Key", key).contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private static String payment(String date, String amount) {
        return "{\"date\":\"%s\",\"method\":\"BANK\",\"amount\":%s}".formatted(date, amount);
    }

    private static String newKey() {
        return UUID.randomUUID().toString();
    }

    private ResultActions pay(String tenant, String harvestId, String date, String amount) throws Exception {
        return mvc.perform(keyed(newKey(), "/api/sales/" + harvestId + "/payments", payment(date, amount))
                .with(manager(tenant)));
    }

    private ResultActions reverse(String tenant, String paymentId) throws Exception {
        return mvc.perform(keyed(newKey(), "/api/sale-payments/" + paymentId + "/reverse",
                "{\"reason\":\"Wrong harvest\"}").with(manager(tenant)));
    }

    private static String firstPaymentId(ResultActions answer) throws Exception {
        return JsonPath.read(answer.andReturn().getResponse().getContentAsString(), "$.payments[0].id");
    }

    private int paymentCount() {
        return jdbc.queryForObject("select count(*) from finance.sale_payments", Integer.class);
    }

    @Test
    void aSaleIsPaidInPartsAndAPaymentReversed() throws Exception {
        farm.add("t1", sale("h1", "2026-11-05", "Blue Fish Co", "500.00"),
                sale("h2", "2026-11-06", "Red Fish Co", "300.00"));

        String first = firstPaymentId(pay("t1", "h1", "2026-11-10", "200")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sale.id").value("h1"))
                .andExpect(jsonPath("$.sale.amount").value(500.0))
                .andExpect(jsonPath("$.sale.paid").value(200.0))
                .andExpect(jsonPath("$.sale.due").value(300.0))
                .andExpect(jsonPath("$.sale.status").value("PART_PAID"))
                .andExpect(jsonPath("$.payments[0].harvestId").value("h1"))
                .andExpect(jsonPath("$.payments[0].date").value("2026-11-10"))
                .andExpect(jsonPath("$.payments[0].method").value("BANK"))
                .andExpect(jsonPath("$.payments[0].amount").value(200.0))
                .andExpect(jsonPath("$.payments[0].reversed").value(false))
                .andExpect(jsonPath("$.payments[0].createdBy").value("ravi")));
        mvc.perform(get("/api/sales?status=PART_PAID").with(manager("t1")))
                .andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.items[0].id").value("h1"))
                .andExpect(content().string(containsString("\"sold\":500.00,\"paid\":200.00,\"owed\":300.00")));
        mvc.perform(get("/api/sales?status=UNPAID").with(manager("t1")))
                .andExpect(jsonPath("$.items[0].id").value("h2"))
                .andExpect(jsonPath("$.items[0].due").value(300.0));
        mvc.perform(get("/api/sales?open=true&size=1").with(manager("t1")))
                .andExpect(jsonPath("$.total").value(2))
                .andExpect(jsonPath("$.totals.owed").value(600.0));
        mvc.perform(get("/api/sales/to-do").with(manager("t1")))
                .andExpect(jsonPath("$.open").value(2))
                .andExpect(jsonPath("$.owed").value(600.0))
                .andExpect(jsonPath("$.withoutHarvest.length()").value(0));

        pay("t1", "h1", "2026-11-11", "300.00").andExpect(jsonPath("$.sale.status").value("PAID"));
        pay("t1", "h1", "2026-11-11", "1")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Nothing is owed for this harvest"));
        mvc.perform(get("/api/sales?open=true").with(manager("t1")))
                .andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.items[0].id").value("h2"));
        mvc.perform(get("/api/sales/entries").with(manager("t1")))
                .andExpect(jsonPath("$[1].paid").value(500.0))
                .andExpect(jsonPath("$[1].status").value("PAID"));

        reverse("t1", first)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.payments.length()").value(3))
                .andExpect(jsonPath("$.payments[0].reversed").value(true))
                .andExpect(jsonPath("$.payments[2].reversalOf").value(first))
                .andExpect(jsonPath("$.payments[2].amount").value(-200.0))
                .andExpect(jsonPath("$.payments[2].reason").value("Wrong harvest"));
        mvc.perform(get("/api/sales/{id}", "h1").with(manager("t1")))
                .andExpect(jsonPath("$.sale.paid").value(300.0))
                .andExpect(jsonPath("$.sale.status").value("PART_PAID"))
                .andExpect(jsonPath("$.payments.length()").value(3));
    }

    @Test
    void manyArePaidInFullAtOnce() throws Exception {
        farm.add("t1", sale("h1", "2026-11-05", "Blue Fish Co", "500.00"),
                sale("h2", "2026-11-06", "Red Fish Co", "300.00"));
        String key = newKey();
        String body = inFull("\"h2\",\"h1\"", "800.00");

        for (int click = 0; click < 2; click++) {
            mvc.perform(keyed(key, "/api/sales/payments", body).with(manager("t1")))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.paid").value(2));
        }
        assertThat(paymentCount()).isEqualTo(2);
        mvc.perform(get("/api/sales/{id}", "h2").with(manager("t1")))
                .andExpect(jsonPath("$.payments[0].date").value("2026-11-06"));
        mvc.perform(keyed(newKey(), "/api/sales/payments", inFull("\"nowhere\"", "1.00")).with(manager("t1")))
                .andExpect(status().isNotFound());
        mvc.perform(keyed(newKey(), "/api/sales/payments", inFull("", "1.00")).with(manager("t1")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Choose 1 to 100 harvests"));
        mvc.perform(keyed(newKey(), "/api/sales/payments", "{\"method\":\"CASH\"}").with(manager("t1")))
                .andExpect(status().isBadRequest());
    }

    private static String inFull(String ids, String expectedTotal) {
        return "{\"harvestIds\":[%s],\"method\":\"CASH\",\"date\":null,\"expectedTotal\":%s}"
                .formatted(ids, expectedTotal);
    }

    @Test
    void anotherSumThanTheConfirmedOneIsNotRecorded() throws Exception {
        farm.add("t1", sale("h1", "2026-11-05", "Blue Fish Co", "500.00"),
                sale("h2", "2026-11-06", "Red Fish Co", "300.00"));
        String both = "\"h1\",\"h2\"";
        pay("t1", "h1", "2026-11-10", "200").andExpect(status().isOk());

        mvc.perform(keyed(newKey(), "/api/sales/payments", inFull(both, "800.00")).with(manager("t1")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("What is owed has changed. Refresh and try again."));
        assertThat(paymentCount()).isOne();
        for (String body : new String[] {"{\"harvestIds\":[\"h1\"],\"method\":\"CASH\"}", inFull(both, "0"),
                inFull(both, "-1"), inFull(both, "600.005")}) {
            mvc.perform(keyed(newKey(), "/api/sales/payments", body).with(manager("t1")))
                    .andExpect(status().isBadRequest());
        }
        assertThat(paymentCount()).isOne();

        mvc.perform(keyed(newKey(), "/api/sales/payments", inFull(both, "600")).with(manager("t1")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paid").value(2));
    }

    @Test
    void aRepeatedReversalAnswersTheSameAndAddsNothing() throws Exception {
        farm.add("t1", sale("h1", "2026-11-05", "Blue Fish Co", "500.00"));
        String path = "/api/sale-payments/" + firstPaymentId(pay("t1", "h1", "2026-11-10", "200")) + "/reverse";
        String key = newKey();
        String body = "{\"reason\":\"Wrong harvest\"}";

        String first = mvc.perform(keyed(key, path, body).with(manager("t1"))).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String again = mvc.perform(keyed(key, path, body).with(manager("t1"))).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        assertThat(again).isEqualTo(first);
        assertThat(paymentCount()).isEqualTo(2);
    }

    @Test
    void paymentsWithoutTheirHarvestsComeInOrderOfPaymentDate() throws Exception {
        farm.add("t1", sale("h1", "2026-11-05", "Blue Fish Co", "500.00"),
                sale("h2", "2026-11-06", "Red Fish Co", "300.00"));
        // Recorded in the other order than they were paid
        String later = firstPaymentId(pay("t1", "h1", "2026-11-12", "200"));
        String earlier = firstPaymentId(pay("t1", "h2", "2026-11-10", "100"));
        farm.remove("t1", "h1");
        farm.remove("t1", "h2");

        mvc.perform(get("/api/sales/to-do").with(manager("t1")))
                .andExpect(jsonPath("$.withoutHarvest.length()").value(2))
                .andExpect(jsonPath("$.withoutHarvest[0].id").value(earlier))
                .andExpect(jsonPath("$.withoutHarvest[1].id").value(later));
    }

    @Test
    void theSameKeyTwiceRecordsOnce() throws Exception {
        farm.add("t1", sale("h1", "2026-11-05", "Blue Fish Co", "500.00"));
        String key = newKey();
        var request = keyed(key, "/api/sales/h1/payments", payment("2026-11-10", "200")).with(manager("t1"));

        String first = mvc.perform(request).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String again = mvc.perform(keyed(key, "/api/sales/h1/payments", payment("2026-11-10", "200"))
                        .with(manager("t1")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();

        assertThat(again).isEqualTo(first);
        assertThat(paymentCount()).isOne();
    }

    @Test
    void aRepeatAfterTheHarvestWentIsNotFound() throws Exception {
        farm.add("t1", sale("h1", "2026-11-05", "Blue Fish Co", "500.00"));
        String key = newKey();
        mvc.perform(keyed(key, "/api/sales/h1/payments", payment("2026-11-10", "200")).with(manager("t1")))
                .andExpect(status().isOk());
        farm.remove("t1", "h1");

        mvc.perform(keyed(key, "/api/sales/h1/payments", payment("2026-11-10", "200")).with(manager("t1")))
                .andExpect(status().isNotFound());
        assertThat(paymentCount()).isOne();
    }

    @Test
    void anUnknownOrAnotherCompanysHarvestIsNeitherReadNorPaidNorReversed() throws Exception {
        farm.add("t1", sale("h1", "2026-11-05", "Blue Fish Co", "500.00"));
        pay("t1", "nowhere", "2026-11-10", "1").andExpect(status().isNotFound());
        mvc.perform(get("/api/sales/{id}", "nowhere").with(manager("t1"))).andExpect(status().isNotFound());
        String paymentId = firstPaymentId(pay("t1", "h1", "2026-11-10", "200"));

        mvc.perform(get("/api/sales/{id}", "h1").with(manager("t2"))).andExpect(status().isNotFound());
        pay("t2", "h1", "2026-11-10", "1").andExpect(status().isNotFound());
        reverse("t2", paymentId).andExpect(status().isNotFound());
        mvc.perform(get("/api/sales/to-do").with(manager("t2")))
                .andExpect(jsonPath("$.withoutHarvest.length()").value(0));
        mvc.perform(get("/api/sales/summary").with(manager("t2")))
                .andExpect(content().string("{\"sold\":0.00,\"received\":0.00,\"owed\":0.00}"));
        assertThat(paymentCount()).isOne();
    }

    @Test
    void aCorrectedHarvestIsOverpaidAndHidesNobodysDebt() throws Exception {
        farm.add("t1", sale("a", "2026-11-05", "Blue Fish Co", "500.00"),
                sale("b", "2026-11-06", "Red Fish Co", "300.00"));
        pay("t1", "a", "2026-11-10", "500").andExpect(status().isOk());
        farm.remove("t1", "a");
        farm.add("t1", sale("a", "2026-11-05", "Blue Fish Co", "400.00"));

        mvc.perform(get("/api/sales").with(manager("t1")))
                .andExpect(jsonPath("$.totals.owed").value(300.0))
                .andExpect(jsonPath("$.totals.paid").value(500.0))
                .andExpect(jsonPath("$.items[1].status").value("OVERPAID"))
                .andExpect(jsonPath("$.items[1].due").value(-100.0));
        mvc.perform(get("/api/sales?open=true").with(manager("t1"))).andExpect(jsonPath("$.total").value(1));
        mvc.perform(get("/api/sales/to-do").with(manager("t1")))
                .andExpect(jsonPath("$.open").value(1))
                .andExpect(jsonPath("$.owed").value(300.0));
        mvc.perform(get("/api/sales/summary").with(manager("t1"))).andExpect(jsonPath("$.owed").value(300.0));
    }

    @Test
    void receivedGoesByPaymentDate() throws Exception {
        farm.add("t1", sale("h1", "2026-11-05", "Blue Fish Co", "500.00"),
                sale("h2", "2026-10-05", "Red Fish Co", "70.00"));
        pay("t1", "h1", "2026-12-10", "500").andExpect(status().isOk());

        mvc.perform(get("/api/sales/summary?from=2026-12-01&to=2026-12-29").with(manager("t1")))
                .andExpect(content().string("{\"sold\":0.00,\"received\":500.00,\"owed\":70.00}"));
        mvc.perform(get("/api/sales/summary?from=2026-11-01&to=2026-11-30").with(manager("t1")))
                .andExpect(content().string("{\"sold\":500.00,\"received\":0.00,\"owed\":70.00}"));
    }

    @Test
    void aPaymentWithoutItsHarvestIsInTheToDo() throws Exception {
        farm.add("t1", sale("h1", "2026-11-05", "Blue Fish Co", "500.00"));
        String paymentId = firstPaymentId(pay("t1", "h1", "2026-11-10", "200"));
        farm.remove("t1", "h1");

        mvc.perform(get("/api/sales/to-do").with(manager("t1")))
                .andExpect(jsonPath("$.open").value(0))
                .andExpect(jsonPath("$.owed").value(0.0))
                .andExpect(jsonPath("$.withoutHarvest.length()").value(1))
                .andExpect(jsonPath("$.withoutHarvest[0].id").value(paymentId))
                .andExpect(jsonPath("$.withoutHarvest[0].harvestId").value("h1"));
        mvc.perform(get("/api/sales/summary").with(manager("t1")))
                .andExpect(content().string("{\"sold\":0.00,\"received\":200.00,\"owed\":0.00}"));
        mvc.perform(get("/api/sales").with(manager("t1")))
                .andExpect(jsonPath("$.total").value(0))
                .andExpect(jsonPath("$.totals.paid").value(0.0));
        mvc.perform(get("/api/sales/entries").with(manager("t1"))).andExpect(jsonPath("$.length()").value(0));

        // The farm is not needed to take the payment back
        farmSales.connect(null);
        reverse("t1", paymentId).andExpect(status().isOk()).andExpect(jsonPath("$.payments.length()").value(2));
        farmSales.connect(farm);
        mvc.perform(get("/api/sales/to-do").with(manager("t1")))
                .andExpect(content().string("{\"open\":0,\"owed\":0.00,\"withoutHarvest\":[]}"));
    }

    @Test
    void anOperatorIsRefused() throws Exception {
        mvc.perform(get("/api/sales").with(role("Operator", "t1"))).andExpect(status().isForbidden());
        mvc.perform(get("/api/sales/entries").with(role("Operator", "t1"))).andExpect(status().isForbidden());
        for (String path : new String[] {"/api/sales/h1", "/api/sales/summary", "/api/sales/to-do"}) {
            mvc.perform(get(path).with(role("Operator", "t1"))).andExpect(status().isForbidden());
        }
        for (String path : new String[] {"/api/sales/h1/payments", "/api/sales/payments",
                "/api/sale-payments/x/reverse"}) {
            mvc.perform(keyed(newKey(), path, "{}").with(role("Operator", "t1"))).andExpect(status().isForbidden());
        }
    }

    @Test
    void withoutTheFarmIncomeSaysSoAndExpensesWork() throws Exception {
        farmSales.connect(null);

        for (String path : new String[] {"/api/sales", "/api/sales/entries", "/api/sales/h1", "/api/sales/summary",
                "/api/sales/to-do"}) {
            mvc.perform(get(path).with(manager("t1")))
                    .andExpect(status().isServiceUnavailable())
                    .andExpect(jsonPath("$.message").value(UNREADABLE))
                    .andExpect(jsonPath("$.type").value("SYSTEM_ERROR"));
        }
        mvc.perform(get("/api/expenses").with(manager("t1"))).andExpect(status().isOk());

        farm.fail(new IllegalStateException("The farm's database is away"));
        farmSales.connect(farm);
        mvc.perform(get("/api/sales").with(manager("t1")))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.message").value(UNREADABLE));
    }
}
