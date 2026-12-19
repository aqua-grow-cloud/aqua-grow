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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The supplier and purchase order endpoints through the whole application. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(PostgresContainerConfig.class)
class OperatorProcurementApiTest {

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;

    @BeforeEach
    @AfterEach
    void clear() {
        jdbc.update("delete from warehouse.purchase_orders");
        jdbc.update("delete from warehouse.suppliers");
        jdbc.update("delete from warehouse.stock_movements");
        jdbc.update("delete from warehouse.stock_items");
    }

    private static RequestPostProcessor operator() {
        return jwt().jwt(j -> j.claim("tenant_id", "operator"))
                .authorities(new SimpleGrantedAuthority("ROLE_warehouse-admin"));
    }

    private static MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder request, String body) {
        return request.with(operator()).contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private String idFrom(MockHttpServletRequestBuilder request) throws Exception {
        return JsonPath.read(mvc.perform(request).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(), "$.id");
    }

    @Test
    void theOperatorBuysFeedFromASupplier() throws Exception {
        String supplier = idFrom(json(post("/api/operator/suppliers"),
                "{\"name\":\"Feed Mill\",\"phone\":\"071\",\"feedTypes\":[\"Grower\"]}"));
        mvc.perform(json(put("/api/operator/suppliers/" + supplier),
                        "{\"name\":\"Feed Mill Ltd\",\"phone\":\"071\",\"feedTypes\":[\"Grower\"]}"))
                .andExpect(status().isOk());
        mvc.perform(get("/api/operator/suppliers").with(operator()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].name").value("Feed Mill Ltd"))
                .andExpect(jsonPath("$[0].feedTypes[0]").value("Grower"));

        String order = idFrom(json(post("/api/operator/orders"),
                "{\"supplierId\":\"" + supplier + "\",\"feedType\":\"Grower\",\"quantity\":80,\"pricePerKg\":12.5}"));
        String path = "/api/operator/orders/" + order;
        mvc.perform(get(path + "/message").with(operator()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.phoneNumber").value("071"));
        mvc.perform(put(path + "/confirm").with(operator()))
                .andExpect(jsonPath("$.status").value("CONFIRMED"));
        mvc.perform(put(path + "/receive").with(operator()))
                .andExpect(jsonPath("$.status").value("RECEIVED"));
        mvc.perform(put(path + "/payment?status=PAID").with(operator()))
                .andExpect(jsonPath("$.paymentStatus").value("PAID"));
        mvc.perform(delete(path).with(operator())).andExpect(status().isBadRequest());
        mvc.perform(get("/api/operator/orders").with(operator()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].status").value("RECEIVED"))
                .andExpect(jsonPath("$[0].pricePerKg").value(12.5));
        mvc.perform(delete("/api/operator/suppliers/" + supplier).with(operator()))
                .andExpect(status().isBadRequest());
    }

    @Test
    void aSupplierNeedsANameAndAnOrderAPrice() throws Exception {
        mvc.perform(json(post("/api/operator/suppliers"), "{\"name\":\" \"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(json(post("/api/operator/orders"),
                        "{\"supplierId\":\"s\",\"feedType\":\"Grower\",\"quantity\":1}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void aCompanyUserCannotReachProcurement() throws Exception {
        RequestPostProcessor farm = jwt().jwt(j -> j.claim("tenant_id", "c1"))
                .authorities(new SimpleGrantedAuthority("ROLE_Admin"));

        mvc.perform(get("/api/operator/suppliers").with(farm)).andExpect(status().isForbidden());
        mvc.perform(get("/api/operator/orders").with(farm)).andExpect(status().isForbidden());
        mvc.perform(put("/api/operator/orders/x/receive").with(farm)).andExpect(status().isForbidden());
    }
}
