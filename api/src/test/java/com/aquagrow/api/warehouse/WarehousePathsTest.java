package com.aquagrow.api.warehouse;

import com.aquagrow.warehouse.contract.WarehouseApi;
import com.aquagrow.api.model.Batch;
import com.aquagrow.api.model.FishSeed;
import com.aquagrow.api.model.Pond;
import com.aquagrow.api.repository.BatchRepository;
import com.aquagrow.api.repository.PondRepository;
import com.aquagrow.api.security.TenantContext;
import com.aquagrow.api.service.PondService;
import com.aquagrow.api.support.PostgresContainerConfig;
import com.zaxxer.hikari.HikariDataSource;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.PersistenceContext;
import org.hibernate.Session;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The paths that call the warehouse run without an open session, so that no database connection is held while the
 * warehouse is asked; every other path keeps it. Also: Hibernate's bind and extract loggers, which would print the
 * feed token, stay off whatever the settings say.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(PostgresContainerConfig.class)
@TestPropertySource(properties = {
        "warehouse.url=http://warehouse.test",
        "warehouse.close-retry-delay=PT1H",
        "cors.allowed-origins=http://localhost:3000",
        "logging.level.org.hibernate.orm.jdbc.bind=TRACE",
        "logging.level.org.hibernate.orm.jdbc.extract=TRACE"
})
class WarehousePathsTest {

    private static final String TENANT = "tenant-1";

    @Autowired private MockMvc mockMvc;
    @Autowired private DataSource dataSource;
    @Autowired private EntityManagerFactory entityManagerFactory;
    @Autowired private JdbcTemplate jdbcTemplate;
    @Autowired private BatchRepository batchRepository;
    @Autowired private PondRepository pondRepository;
    @PersistenceContext private EntityManager entityManager;
    @MockitoBean private WarehouseClient warehouse;
    @MockitoBean private PondService pondService;

    private final List<Integer> connectionsDuringCalls = new CopyOnWriteArrayList<>();
    private final List<Boolean> sessionDuringCalls = new CopyOnWriteArrayList<>();
    private String batchId;

    @BeforeEach
    void setUp() {
        jdbcTemplate.execute("TRUNCATE feed_access_links, feed_company_statuses, fish_seeds, batches, ponds CASCADE");
        TenantContext.setTenantId(TENANT);
        try {
            String pondId = pondRepository.save(Pond.builder().name("North").status("Active").tenantId(TENANT)
                    .build()).getId();
            batchId = batchRepository.save(Batch.builder().name("Batch 7").tenantId(TENANT)
                    .stockingDate(LocalDate.now())
                    .fishSeeds(List.of(FishSeed.builder().pondId(pondId).fishTypeId("ft").quantity(10)
                            .tenantId(TENANT).status("Active").build()))
                    .build()).getId();
        } finally {
            TenantContext.clear();
        }
        when(warehouse.me()).thenAnswer(call -> observe("ENROLLED"));
        when(warehouse.availability()).thenAnswer(call -> observe(List.of()));
        when(warehouse.myAccesses()).thenAnswer(call -> observe(List.of()));
        when(warehouse.requestAccess(anyString(), anyString())).thenAnswer(call -> observe(new WarehouseApi.Access(
                "a1", TENANT, null, TENANT, batchId, "Batch 7", List.of("North"), List.of("Grower"),
                new BigDecimal("100"), LocalDate.of(2026, 12, 20), LocalDate.of(2027, 3, 1), List.of(), null, null,
                null, "PENDING", false, false, Instant.now(), null, null, null, null, null)));
        when(warehouse.changeAccess(anyString(), anyString(), any())).thenAnswer(call -> observe(
                new WarehouseApi.AccessChange("c1", "a1", List.of("Grower"), new BigDecimal("280"),
                        LocalDate.of(2027, 3, 31), "PENDING", Instant.now(), null)));
        when(pondService.getAllPonds()).thenAnswer(call -> observe(List.of()));
    }

    @Test
    void readingFeedAccessHoldsNoConnectionWhileTheWarehouseIsAsked() throws Exception {
        mockMvc.perform(signedIn(get("/api/feed-access"))).andExpect(status().isOk());

        assertThat(connectionsDuringCalls).hasSize(3).containsOnly(0);
        assertThat(sessionDuringCalls).containsOnly(false);
    }

    @Test
    void askingForFeedHoldsNoConnectionWhileTheWarehouseIsAsked() throws Exception {
        mockMvc.perform(signedIn(post("/api/feed-access"))
                        .header("Idempotency-Key", "k-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"batchId\":\"" + batchId + "\",\"feedTypes\":[\"Grower\"],"
                                + "\"expectedKgPerDay\":100,\"validFrom\":\"2026-12-20\",\"validTo\":\"2027-03-01\"}"))
                .andExpect(status().isOk());

        assertThat(connectionsDuringCalls).isNotEmpty().containsOnly(0);
        assertThat(sessionDuringCalls).containsOnly(false);
    }

    @Test
    void changingAccessHoldsNoConnectionWhileTheWarehouseIsAsked() throws Exception {
        askingForFeedHoldsNoConnectionWhileTheWarehouseIsAsked();
        connectionsDuringCalls.clear();
        sessionDuringCalls.clear();

        mockMvc.perform(signedIn(post("/api/feed-access/a1/changes"))
                        .header("Idempotency-Key", "k-2")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"feedTypes\":[\"Grower\"],\"maxKgPerDay\":280,\"validTo\":\"2027-03-31\"}"))
                .andExpect(status().isOk());

        assertThat(connectionsDuringCalls).hasSize(1).containsOnly(0);
        assertThat(sessionDuringCalls).containsOnly(false);
    }

    @Test
    void otherPathsKeepTheOpenSessionAndTheTenantFilter() throws Exception {
        List<Object> filters = new CopyOnWriteArrayList<>();
        doAnswer(call -> {
            filters.add(String.valueOf(entityManager.unwrap(Session.class).getEnabledFilter("tenantFilter")
                    .getParameterValue("tenantId")));
            return observe(List.of());
        }).when(pondService).getAllPonds();

        mockMvc.perform(signedIn(get("/api/ponds"))).andExpect(status().isOk());

        assertThat(sessionDuringCalls).containsExactly(true);
        assertThat(filters).containsExactly(TENANT);
    }

    @Test
    void hibernateNeverLogsBoundOrReadValues() {
        assertThat(LoggerFactory.getLogger("org.hibernate.orm.jdbc.bind").isTraceEnabled()).isFalse();
        assertThat(LoggerFactory.getLogger("org.hibernate.orm.jdbc.bind").isDebugEnabled()).isFalse();
        assertThat(LoggerFactory.getLogger("org.hibernate.orm.jdbc.extract").isTraceEnabled()).isFalse();
    }

    private <T> T observe(T answer) {
        connectionsDuringCalls.add(((HikariDataSource) dataSource).getHikariPoolMXBean().getActiveConnections());
        sessionDuringCalls.add(TransactionSynchronizationManager.hasResource(entityManagerFactory));
        return answer;
    }

    private static MockHttpServletRequestBuilder signedIn(MockHttpServletRequestBuilder request) {
        return request.with(jwt().jwt(token -> token.claim("tenant_id", TENANT)));
    }
}
