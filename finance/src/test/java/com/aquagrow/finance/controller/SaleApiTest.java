package com.aquagrow.finance.controller;

import com.aquagrow.finance.contract.HarvestSale;
import com.aquagrow.finance.service.FarmSales;
import com.aquagrow.finance.support.FakeHarvestSales;
import com.aquagrow.finance.support.PostgresContainerConfig;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.math.BigDecimal;

import static com.aquagrow.finance.support.FakeHarvestSales.sale;
import static com.aquagrow.finance.support.Logins.branchManager;
import static com.aquagrow.finance.support.Logins.manager;
import static com.aquagrow.finance.support.Logins.role;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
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

    private final FakeHarvestSales farm = new FakeHarvestSales();

    @BeforeEach
    void connect() {
        farmSales.connect(farm);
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
                    .andExpect(jsonPath("$.totals.sold").value(0));
            mvc.perform(get("/api/sales/entries").with(other)).andExpect(jsonPath("$.length()").value(0));
        }
    }

    @Test
    void anOperatorIsRefused() throws Exception {
        mvc.perform(get("/api/sales").with(role("Operator", "t1"))).andExpect(status().isForbidden());
        mvc.perform(get("/api/sales/entries").with(role("Operator", "t1"))).andExpect(status().isForbidden());
    }

    @Test
    void withoutTheFarmIncomeSaysSoAndExpensesWork() throws Exception {
        farmSales.connect(null);

        for (String path : new String[] {"/api/sales", "/api/sales/entries"}) {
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
