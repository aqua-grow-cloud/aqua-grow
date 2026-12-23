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

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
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
        jdbc.update("delete from warehouse.idempotency_keys");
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

    private static MockHttpServletRequestBuilder keyed(MockHttpServletRequestBuilder request, String key) {
        return request.header("Idempotency-Key", key);
    }

    private static MockHttpServletRequestBuilder keyed(MockHttpServletRequestBuilder request) {
        return keyed(request, UUID.randomUUID().toString());
    }

    private int count(String table) {
        return jdbc.queryForObject("select count(*) from warehouse." + table, Integer.class);
    }

    private String idFrom(MockHttpServletRequestBuilder request) throws Exception {
        return JsonPath.read(mvc.perform(request).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(), "$.id");
    }

    @Test
    void theOperatorBuysFeedFromASupplier() throws Exception {
        String supplier = idFrom(keyed(json(post("/api/operator/suppliers"),
                "{\"name\":\"Feed Mill\",\"phone\":\"071\",\"feedTypes\":[\"Grower\"]}")));
        mvc.perform(json(put("/api/operator/suppliers/" + supplier),
                        "{\"name\":\"Feed Mill Ltd\",\"phone\":\"071\",\"feedTypes\":[\"Grower\"]}"))
                .andExpect(status().isOk());
        mvc.perform(get("/api/operator/suppliers").with(operator()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].name").value("Feed Mill Ltd"))
                .andExpect(jsonPath("$[0].feedTypes[0]").value("Grower"));

        String order = idFrom(keyed(json(post("/api/operator/orders"),
                "{\"supplierId\":\"" + supplier + "\",\"feedType\":\"Grower\",\"quantity\":80,\"pricePerKg\":12.5}")));
        String path = "/api/operator/orders/" + order;
        mvc.perform(get(path + "/message").with(operator()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.phoneNumber").value("071"));
        mvc.perform(put(path + "/confirm").with(operator()))
                .andExpect(jsonPath("$.status").value("CONFIRMED"));
        mvc.perform(keyed(put(path + "/receive").with(operator())))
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
        mvc.perform(keyed(json(post("/api/operator/suppliers"), "{\"name\":\" \"}")))
                .andExpect(status().isBadRequest());
        mvc.perform(keyed(json(post("/api/operator/orders"),
                        "{\"supplierId\":\"s\",\"feedType\":\"Grower\",\"quantity\":1}")))
                .andExpect(status().isBadRequest());
    }

    @Test
    void whOperatorWithNoCompanyOrdersFeed() throws Exception {
        String supplier = idFrom(keyed(json(post("/api/operator/suppliers"), "{\"name\":\"Feed Mill\"}")));
        RequestPostProcessor buyer = jwt().authorities(new SimpleGrantedAuthority("ROLE_wh-operator"));

        mvc.perform(post("/api/operator/orders").with(buyer).header("Idempotency-Key", "buy-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"supplierId\":\"" + supplier
                                + "\",\"feedType\":\"Grower\",\"quantity\":80,\"pricePerKg\":1}"))
                .andExpect(status().isOk());
        mvc.perform(get("/api/operator/orders").with(buyer)).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1));
        mvc.perform(get("/api/operator/suppliers").with(buyer)).andExpect(status().isOk());
        mvc.perform(get("/api/operator/stock").with(buyer)).andExpect(status().isOk());
    }

    @Test
    void creatingAndReceivingNeedAnIdempotencyKey() throws Exception {
        String supplier = idFrom(keyed(json(post("/api/operator/suppliers"), "{\"name\":\"Feed Mill\"}")));
        String order = idFrom(keyed(json(post("/api/operator/orders"),
                "{\"supplierId\":\"" + supplier + "\",\"feedType\":\"Grower\",\"quantity\":80,\"pricePerKg\":1}")));

        mvc.perform(json(post("/api/operator/suppliers"), "{\"name\":\"Other Mill\"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(json(post("/api/operator/orders"),
                        "{\"supplierId\":\"" + supplier + "\",\"feedType\":\"Grower\",\"quantity\":1,\"pricePerKg\":1}"))
                .andExpect(status().isBadRequest());
        mvc.perform(put("/api/operator/orders/" + order + "/receive").with(operator()))
                .andExpect(status().isBadRequest());

        assertThat(count("suppliers")).isOne();
        assertThat(count("purchase_orders")).isOne();
        assertThat(count("stock_items")).isZero();
    }

    @Test
    void repeatedCreatesAndReceivesHappenOnce() throws Exception {
        String supplierBody = "{\"name\":\"Feed Mill\"}";
        String supplier = idFrom(keyed(json(post("/api/operator/suppliers"), supplierBody), "s1"));
        assertThat(idFrom(keyed(json(post("/api/operator/suppliers"), supplierBody), "s1"))).isEqualTo(supplier);

        String orderBody = "{\"supplierId\":\"" + supplier + "\",\"feedType\":\"Grower\",\"quantity\":80,\"pricePerKg\":1}";
        String order = idFrom(keyed(json(post("/api/operator/orders"), orderBody), "o1"));
        assertThat(idFrom(keyed(json(post("/api/operator/orders"), orderBody), "o1"))).isEqualTo(order);

        mvc.perform(keyed(put("/api/operator/orders/" + order + "/receive").with(operator()), "r1"))
                .andExpect(status().isOk());
        mvc.perform(keyed(put("/api/operator/orders/" + order + "/receive").with(operator()), "r1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("RECEIVED"));

        assertThat(count("suppliers")).isOne();
        assertThat(count("purchase_orders")).isOne();
        assertThat(count("stock_movements")).isOne();
    }

    @Test
    void oneKeyCannotStandForTwoOperations() throws Exception {
        String supplier = idFrom(keyed(json(post("/api/operator/suppliers"), "{\"name\":\"Feed Mill\"}")));
        String orderBody = "{\"supplierId\":\"" + supplier + "\",\"feedType\":\"Grower\",\"quantity\":80,\"pricePerKg\":1}";
        String first = idFrom(keyed(json(post("/api/operator/orders"), orderBody)));
        String second = idFrom(keyed(json(post("/api/operator/orders"), orderBody)));

        mvc.perform(keyed(put("/api/operator/orders/" + first + "/receive").with(operator()), "k"))
                .andExpect(status().isOk());
        mvc.perform(keyed(put("/api/operator/orders/" + second + "/receive").with(operator()), "k"))
                .andExpect(status().isUnprocessableContent());
        mvc.perform(keyed(json(post("/api/operator/suppliers"), "{\"name\":\"Feed Mill\"}"), "k"))
                .andExpect(status().isUnprocessableContent());

        assertThat(count("stock_movements")).isOne();
        assertThat(count("suppliers")).isOne();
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
