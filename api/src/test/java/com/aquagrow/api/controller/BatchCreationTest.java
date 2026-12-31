package com.aquagrow.api.controller;

import com.aquagrow.api.model.Batch;
import com.aquagrow.api.model.CultivationType;
import com.aquagrow.api.model.FishType;
import com.aquagrow.api.model.Pond;
import com.aquagrow.api.repository.BatchRepository;
import com.aquagrow.api.repository.FishStockBalanceRepository;
import com.aquagrow.api.repository.FishTypeRepository;
import com.aquagrow.api.repository.PondRepository;
import com.aquagrow.api.security.TenantContext;
import com.aquagrow.api.service.BatchService;
import com.aquagrow.api.service.FishStockBalanceService;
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
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** New batches through the endpoint, as committed to the database. */
@PostgresTest
@ImportAutoConfiguration(JacksonAutoConfiguration.class)
@Import({BatchController.class, BatchService.class, FishStockBalanceService.class})
class BatchCreationTest {

    private static final String TENANT = "tenant-1";

    @Autowired private BatchController batchController;
    @Autowired private BatchRepository batchRepository;
    @Autowired private PondRepository pondRepository;
    @Autowired private FishTypeRepository fishTypeRepository;
    @Autowired private FishStockBalanceRepository fishStockBalanceRepository;
    @Autowired private JsonMapper jsonMapper;
    @Autowired private JdbcTemplate jdbcTemplate;
    @Autowired private PlatformTransactionManager transactionManager;

    private MockMvc mockMvc;
    private String pondId;
    private String fishTypeId;

    @BeforeEach
    void setUp() {
        jdbcTemplate.execute("TRUNCATE harvest_logs, fish_stock_events, fish_stock_balances, "
                + "fish_seeds, batches, ponds, fish_types CASCADE");
        TenantContext.setTenantId(TENANT);
        pondId = pondRepository.save(Pond.builder().name("P1").status("Active").tenantId(TENANT).build()).getId();
        fishTypeId = fishTypeRepository.save(FishType.builder()
                .name("Rohu").cultivationType(CultivationType.OTHER).tenantId(TENANT).build()).getId();
        mockMvc = MockMvcBuilders.standaloneSetup(batchController)
                .setMessageConverters(new JacksonJsonHttpMessageConverter(jsonMapper))
                .build();
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    @Test
    void aSecondBatchStartsInAPondWhoseBatchIsStillActive() throws Exception {
        startBatch("First", 100);
        startBatch("Second", 40);

        new TransactionTemplate(transactionManager).executeWithoutResult(transaction ->
                assertThat(batchRepository.findAll()).extracting(Batch::getName, Batch::getStatus)
                        .containsExactlyInAnyOrder(tuple("First", "Active"), tuple("Second", "Active")));
        assertThat(fishStockBalanceRepository.findByTenantIdAndPondIdAndFishTypeId(TENANT, pondId, fishTypeId)
                .orElseThrow().getBalance()).isEqualTo(140);
    }

    /** Sends the body of the "Start New Batch" form: the fish carry no status. */
    private void startBatch(String name, int quantity) throws Exception {
        String body = """
                {"name":"%s","stockingDate":"2026-12-31","status":"Active",
                 "fishSeeds":[{"pondId":"%s","date":"2026-12-31","fishTypeId":"%s","quantity":"%d"}]}
                """.formatted(name, pondId, fishTypeId, quantity);

        mockMvc.perform(post("/api/batches").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("Active"));
    }
}
