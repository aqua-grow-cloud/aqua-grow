package com.aquagrow.warehouse.controller;

import com.aquagrow.warehouse.support.PostgresContainerConfig;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.util.List;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The usage reports through the whole application. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(PostgresContainerConfig.class)
class UsageApiTest {

    private static final String RANGE = "?from=2026-11&to=2026-12";

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;

    @BeforeEach
    void setUp() {
        clear();
        jdbc.update("insert into warehouse.companies (tenant_id, name, status, version) values "
                + "('c1', 'Blue Farm', 'ACTIVE', 0), ('c2', 'Green Farm', 'SUSPENDED', 0)");
        jdbc.update("insert into warehouse.stock_items (id, tenant_id, feed_type, feed_key, on_hand_kg, version) "
                + "values ('i', 'operator', 'Grower', 'grower', 0, 0)");
        jdbc.update("insert into warehouse.feed_access (id, tenant_id, account_id, batch_id, batch_name, pond_names, "
                + "requested_feed_types, expected_kg_per_day, requested_from, requested_to, feed_types, status, "
                + "created_at, version) values ('a', 'c1', 'c1', 'batch-1', 'Batch 1', '{}', '{}', 1, "
                + "date '2026-01-01', date '2027-12-31', '{}', 'PENDING', now(), 0)");
        issue("i1", "c1", "2026-11-30", 10);
        issue("i2", "c2", "2026-12-01", 20);
    }

    @AfterEach
    void clear() {
        for (String table : List.of("feed_issues", "feed_access", "stock_items", "companies")) {
            jdbc.update("delete from warehouse." + table);
        }
    }

    private void issue(String id, String companyId, String date, int kg) {
        jdbc.update("insert into warehouse.feed_issues (id, tenant_id, account_id, access_id, batch_id, batch_name, "
                + "pond_names, stock_item_id, feed_type, feeding_date, kg, from_reserved_kg, returned_kg, "
                + "price_per_kg, draw_id, created_at, version) values (?, ?, ?, 'a', 'batch-1', 'Batch 1', '{}', "
                + "'i', 'Grower', cast(? as date), ?, 0, 0, 1, 'd', now(), 0)", id, companyId, companyId, date, kg);
    }

    private static RequestPostProcessor operator() {
        return jwt().jwt(j -> j.claim("tenant_id", "operator"))
                .authorities(new SimpleGrantedAuthority("ROLE_warehouse-admin"));
    }

    private static RequestPostProcessor user(String companyId) {
        return jwt().jwt(j -> j.claim("tenant_id", companyId)).authorities(new SimpleGrantedAuthority("ROLE_Admin"));
    }

    private static RequestPostProcessor system() {
        return jwt().jwt(j -> j.subject("api"))
                .authorities(new SimpleGrantedAuthority("ROLE_warehouse-system"));
    }

    @Test
    void theOperatorSeesEveryCompanysUsage() throws Exception {
        mvc.perform(get("/api/operator/usage" + RANGE).with(operator()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].companyId").value("c1"))
                .andExpect(jsonPath("$[0].companyName").value("Blue Farm"))
                .andExpect(jsonPath("$[0].batchId").value("batch-1"))
                .andExpect(jsonPath("$[0].batchName").value("Batch 1"))
                .andExpect(jsonPath("$[0].month").value("2026-11"))
                .andExpect(jsonPath("$[0].feedType").value("Grower"))
                .andExpect(jsonPath("$[0].netKg").value(10.0))
                .andExpect(jsonPath("$[1].companyName").value("Green Farm"));
    }

    @Test
    void aCompanySeesItsOwnAndNeverTheOperatorReport() throws Exception {
        mvc.perform(get("/api/usage/mine" + RANGE + "&feedType=grower").with(user("c1")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].companyId").value("c1"));
        mvc.perform(get("/api/usage/mine" + RANGE).with(user("c3")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
        mvc.perform(get("/api/operator/usage" + RANGE).with(user("c1"))).andExpect(status().isForbidden());
        mvc.perform(get("/api/operator/usage").with(system())).andExpect(status().isForbidden());
        mvc.perform(get("/api/usage/mine").with(system())).andExpect(status().isForbidden());
    }

    @Test
    void aBadRangeOrMonthIsRefused() throws Exception {
        mvc.perform(get("/api/operator/usage?from=2026-12&to=2026-11").with(operator()))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/usage/mine?from=2026-13").with(user("c1"))).andExpect(status().isBadRequest());
    }
}
