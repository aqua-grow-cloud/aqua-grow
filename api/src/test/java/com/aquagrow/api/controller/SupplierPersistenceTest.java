package com.aquagrow.api.controller;

import com.aquagrow.api.model.Supplier;
import com.aquagrow.api.repository.SupplierRepository;
import com.aquagrow.api.security.TenantContext;
import com.aquagrow.api.support.PostgresTest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.jackson.autoconfigure.JacksonAutoConfiguration;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Supplier writes through the endpoint, as committed to the database. */
@PostgresTest
@ImportAutoConfiguration(JacksonAutoConfiguration.class)
@Import(SupplierController.class)
class SupplierPersistenceTest {

    private static final String TENANT = "tenant-1";

    @Autowired private SupplierController supplierController;
    @Autowired private SupplierRepository supplierRepository;
    @Autowired private JsonMapper jsonMapper;
    @Autowired private JdbcTemplate jdbcTemplate;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        jdbcTemplate.execute("TRUNCATE suppliers CASCADE");
        TenantContext.setTenantId(TENANT);
        mockMvc = MockMvcBuilders.standaloneSetup(supplierController)
                .setMessageConverters(new JacksonJsonHttpMessageConverter(jsonMapper))
                .build();
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    @Test
    void createSupplier_withoutId_persistsSupplierWithGeneratedId() throws Exception {
        // The body the Suppliers page sends for a new supplier.
        String body = """
                {"name":"Sneha Feeds","phone":"","whatsappNumber":"","address":"",
                 "feedTypes":["Sneha Feed"],"orderTemplate":""}
                """;

        mockMvc.perform(post("/api/suppliers").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk());

        assertThat(supplierRepository.findAll()).singleElement().satisfies(supplier -> {
            assertThat(supplier.getId()).isNotBlank();
            assertThat(supplier.getTenantId()).isEqualTo(TENANT);
            assertThat(supplier.getCreatedAt()).isNotNull();
            assertThat(supplier.getUpdatedAt()).isNotNull();
        });
    }
}
