package com.aquagrow.warehouse.controller;

import com.aquagrow.warehouse.security.OperatorScope;
import com.aquagrow.warehouse.service.StockService;
import com.aquagrow.warehouse.support.PostgresContainerConfig;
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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.math.BigDecimal;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The stock endpoints through the whole application. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(PostgresContainerConfig.class)
class OperatorStockApiTest {

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired StockService stock;

    private String id;

    @BeforeEach
    void receiveSomeStock() {
        clear();
        jdbc.update("insert into warehouse.companies (tenant_id, name, status, version) "
                + "values ('c1', 'Blue Farm', 'ACTIVE', 0)");
        // No caller is bound here, so nothing is filtered or guarded
        id = OperatorScope.call(() -> stock.receive("Grower 3mm", BigDecimal.valueOf(100), "o1")).getId();
    }

    @AfterEach
    void clear() {
        jdbc.update("delete from warehouse.idempotency_keys");
        jdbc.update("delete from warehouse.company_prices");
        jdbc.update("delete from warehouse.stock_movements");
        jdbc.update("delete from warehouse.stock_items");
        jdbc.update("delete from warehouse.companies");
    }

    private static RequestPostProcessor operator() {
        return jwt().jwt(j -> j.claim("tenant_id", "operator"))
                .authorities(new SimpleGrantedAuthority("ROLE_warehouse-admin"));
    }

    private static MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder request, String body) {
        return request.with(operator()).contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private static MockHttpServletRequestBuilder adjustment(String key, String body) {
        return json(post("/api/operator/stock/adjustments"), body).header("Idempotency-Key", key);
    }

    private static MockHttpServletRequestBuilder adjustment(String body) {
        return adjustment(UUID.randomUUID().toString(), body);
    }

    private BigDecimal onHand() {
        return jdbc.queryForObject("select on_hand_kg from warehouse.stock_items", BigDecimal.class);
    }

    private int movementCount() {
        return jdbc.queryForObject("select count(*) from warehouse.stock_movements", Integer.class);
    }

    @Test
    void theOperatorListsStockAdjustsItAndReadsItsHistory() throws Exception {
        mvc.perform(adjustment("{\"feedType\":\"grower 3mm\",\"deltaKg\":-2.5,\"reason\":\"spoiled\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.onHandKg").value(97.5));

        mvc.perform(get("/api/operator/stock").with(operator()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(id))
                .andExpect(jsonPath("$[0].feedType").value("Grower 3mm"))
                .andExpect(jsonPath("$[0].onHandKg").value(97.5));

        mvc.perform(get("/api/operator/stock/movements?feedType=Grower 3mm").with(operator()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].type").value("ADJUSTMENT"))
                .andExpect(jsonPath("$[0].feedType").value("Grower 3mm"))
                .andExpect(jsonPath("$[0].reference").value("spoiled"))
                .andExpect(jsonPath("$[0].balanceKg").value(97.5))
                .andExpect(jsonPath("$[0].createdAt").isNotEmpty())
                .andExpect(jsonPath("$[1].type").value("RECEIPT"));
    }

    @Test
    void anAdjustmentWithoutAReasonIsRefused() throws Exception {
        mvc.perform(adjustment("{\"feedType\":\"Grower 3mm\",\"deltaKg\":-1,\"reason\":\" \"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void anAdjustmentWithoutAnIdempotencyKeyIsRefused() throws Exception {
        String body = "{\"feedType\":\"Grower 3mm\",\"deltaKg\":-1,\"reason\":\"spoiled\"}";

        mvc.perform(json(post("/api/operator/stock/adjustments"), body)).andExpect(status().isBadRequest());
        mvc.perform(adjustment(" ", body)).andExpect(status().isBadRequest());

        assertThat(onHand()).isEqualByComparingTo("100");
    }

    @Test
    void aRepeatedAdjustmentIsMadeOnceAndAnswersAsTheFirst() throws Exception {
        String body = "{\"feedType\":\"Grower 3mm\",\"deltaKg\":-2.5,\"reason\":\"spoiled\"}";
        String first = mvc.perform(adjustment("k1", body)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        String again = mvc.perform(adjustment("k1", body)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        assertThat(again).isEqualTo(first);
        assertThat(onHand()).isEqualByComparingTo("97.5");
        assertThat(movementCount()).isEqualTo(2);
        mvc.perform(adjustment("k1", "{\"feedType\":\"Grower 3mm\",\"deltaKg\":-3,\"reason\":\"spoiled\"}"))
                .andExpect(status().isUnprocessableContent());
        assertThat(onHand()).isEqualByComparingTo("97.5");
    }

    @Test
    void aRefusedAdjustmentLeavesItsKeyFree() throws Exception {
        mvc.perform(adjustment("k1", "{\"feedType\":\"Grower 3mm\",\"deltaKg\":-500,\"reason\":\"spoiled\"}"))
                .andExpect(status().isBadRequest());

        mvc.perform(adjustment("k1", "{\"feedType\":\"Grower 3mm\",\"deltaKg\":-5,\"reason\":\"spoiled\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.onHandKg").value(95));
        assertThat(jdbc.queryForList("select tenant_id from warehouse.idempotency_keys", String.class))
                .containsExactly("operator");
    }

    @Test
    void theOperatorSetsPricesAndThresholds() throws Exception {
        mvc.perform(json(put("/api/operator/stock/" + id), "{\"sellingPrice\":80,\"threshold\":20}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sellingPrice").value(80))
                .andExpect(jsonPath("$.threshold").value(20));

        String companyPrice = "/api/operator/stock/" + id + "/company-prices/c1";
        mvc.perform(json(put(companyPrice), "{\"pricePerKg\":75.5}")).andExpect(status().isOk());
        mvc.perform(get("/api/operator/stock/" + id + "/company-prices").with(operator()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].companyId").value("c1"))
                .andExpect(jsonPath("$[0].pricePerKg").value(75.5));

        mvc.perform(delete(companyPrice).with(operator())).andExpect(status().isOk());
        mvc.perform(get("/api/operator/stock/" + id + "/company-prices").with(operator()))
                .andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void aCompanyUserCannotReachStock() throws Exception {
        RequestPostProcessor farm = jwt().jwt(j -> j.claim("tenant_id", "c1"))
                .authorities(new SimpleGrantedAuthority("ROLE_Admin"));

        mvc.perform(get("/api/operator/stock").with(farm)).andExpect(status().isForbidden());
        mvc.perform(get("/api/operator/stock/movements").with(farm)).andExpect(status().isForbidden());
        mvc.perform(get("/api/operator/stock/" + id + "/company-prices").with(farm))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/operator/stock/adjustments").with(farm)
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void aCompanyThatOnlyAskedGetsNoReservationOrPrice() throws Exception {
        for (String status : new String[] {"REQUESTED", "REJECTED"}) {
            jdbc.update("update warehouse.companies set status = ? where tenant_id = 'c1'", status);

            mvc.perform(json(put("/api/operator/stock/" + id + "/company-prices/c1"), "{\"pricePerKg\":75.5}"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.message").value("This company is not enrolled"));
            mvc.perform(json(put("/api/operator/reservations"),
                            "{\"companyId\":\"c1\",\"feedType\":\"Grower 3mm\",\"kg\":10}"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.message").value("This company is not enrolled"));
        }
    }
}
