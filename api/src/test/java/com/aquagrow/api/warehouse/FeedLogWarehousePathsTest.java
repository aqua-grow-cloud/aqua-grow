package com.aquagrow.api.warehouse;

import com.aquagrow.warehouse.contract.WarehouseApi;
import com.aquagrow.api.model.FeedAccessLink;
import com.aquagrow.api.model.FeedLog;
import com.aquagrow.api.model.FeedStock;
import com.aquagrow.api.repository.FeedAccessLinkRepository;
import com.aquagrow.api.repository.FeedLogRepository;
import com.aquagrow.api.repository.FeedStockRepository;
import com.aquagrow.api.security.TenantContext;
import com.aquagrow.api.support.PostgresContainerConfig;
import com.zaxxer.hikari.HikariDataSource;
import jakarta.persistence.EntityManagerFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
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
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The feed log writes run without an open session, so that no database connection is held while the warehouse is
 * asked, and still keep each farm to its own records, whether the company is switched on or not. Reading feed logs
 * keeps its session and tenant filter. Local stock writes are refused for a switched-on company before a session is
 * opened.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(PostgresContainerConfig.class)
@TestPropertySource(properties = {
        "warehouse.url=http://warehouse.test",
        "warehouse.close-retry-delay=PT1H",
        "warehouse.draw-recovery-delay=PT1H",
        "cors.allowed-origins=http://localhost:3000"
})
class FeedLogWarehousePathsTest {

    private static final String TENANT = "tenant-1";
    private static final String OTHER = "tenant-2";
    private static final String FEED = "Grower 3mm";
    private static final String NEW_STOCK =
            "{\"id\":\"s-new\",\"feedType\":\"Starter\",\"currentStock\":10,\"threshold\":1,\"unit\":\"kg\"}";

    @Autowired private MockMvc mockMvc;
    @Autowired private DataSource dataSource;
    @Autowired private EntityManagerFactory entityManagerFactory;
    @Autowired private JdbcTemplate jdbcTemplate;
    @Autowired private FeedLogRepository feedLogs;
    @Autowired private FeedStockRepository feedStocks;
    @Autowired private FeedAccessLinkRepository accessLinks;
    @MockitoBean private WarehouseClient warehouse;

    private final List<Integer> connectionsDuringCalls = new CopyOnWriteArrayList<>();
    private final List<Boolean> sessionDuringCalls = new CopyOnWriteArrayList<>();
    private String theirLogId;

    @BeforeEach
    void setUp() {
        jdbcTemplate.execute("TRUNCATE feed_draws, feed_returns, feed_log_issues, feed_logs, feed_stock, "
                + "feed_access_links, feed_company_statuses CASCADE");
        TenantContext.clear();
        feedStocks.save(FeedStock.builder().feedType(FEED).currentStock(100.0).threshold(1.0).tenantId(TENANT)
                .build());
        feedStocks.save(FeedStock.builder().feedType(FEED).currentStock(100.0).threshold(1.0).tenantId(OTHER)
                .build());
        theirLogId = feedLogs.save(FeedLog.builder().batchId("theirs").date(LocalDate.now()).feedType(FEED)
                .amount(25.0).tenantId(OTHER).build()).getId();
        accessLinks.save(FeedAccessLink.builder().tenantId(TENANT).companyId(TENANT).batchId("batch-1")
                .requestKey("r-1").requestBody("{}").accessId("acc-1").feedToken("tok-1").createdAt(Instant.now())
                .build());
        when(warehouse.draw(anyString(), anyString(), anyString())).thenAnswer(call -> observe(
                new WarehouseApi.DrawResult(List.of(new WarehouseApi.DrawResult.Issued("i-1", LocalDate.now(),
                        new BigDecimal("40.000"), BigDecimal.ONE)))));
        when(warehouse.returnFeed(anyString(), anyString(), any())).thenAnswer(call -> observe(
                new WarehouseApi.ReturnResult("i-1", call.getArgument(2), BigDecimal.ZERO)));
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    @Test
    void feedingThroughTheWarehouseHoldsNoConnectionWhileItIsAsked() throws Exception {
        switchedOn(true);

        String id = logFeeding("k-1");
        mockMvc.perform(signedIn(put("/api/feed-logs/" + id)).header("Idempotency-Key", "k-2")
                        .contentType(MediaType.APPLICATION_JSON).content(feeding(30)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.amount", is(30.0)));
        mockMvc.perform(signedIn(delete("/api/feed-logs/" + id)).header("Idempotency-Key", "k-3"))
                .andExpect(status().isNoContent());

        verify(warehouse).draw(anyString(), anyString(), anyString());
        assertThat(connectionsDuringCalls).hasSizeGreaterThanOrEqualTo(4).containsOnly(0);
        assertThat(sessionDuringCalls).containsOnly(false);
        assertThat(stockOf(TENANT)).isEqualTo(100.0);
        assertThat(feedLogs.findById(theirLogId)).isPresent();
    }

    @Test
    void aCompanyThatIsNotSwitchedOnFeedsFromItsOwnStockAsBefore() throws Exception {
        switchedOn(false);

        String id = logFeeding(null);
        mockMvc.perform(signedIn(put("/api/feed-logs/" + id)).contentType(MediaType.APPLICATION_JSON)
                        .content(feeding(30)))
                .andExpect(status().isOk());

        assertThat(stockOf(TENANT)).isEqualTo(70.0);
        assertThat(stockOf(OTHER)).isEqualTo(100.0);
        assertThat(connectionsDuringCalls).isNotEmpty().containsOnly(0);
        verify(warehouse, never()).draw(anyString(), anyString(), anyString());
    }

    @Test
    void anotherFarmsLogCannotBeChangedOnThePathsWithoutASession() throws Exception {
        for (boolean on : new boolean[]{true, false}) {
            switchedOn(on);
            mockMvc.perform(signedIn(put("/api/feed-logs/" + theirLogId)).contentType(MediaType.APPLICATION_JSON)
                            .content(feeding(1)))
                    .andExpect(status().isNotFound());
            mockMvc.perform(signedIn(delete("/api/feed-logs/" + theirLogId)))
                    .andExpect(status().isNotFound());
        }

        FeedLog theirs = feedLogs.findById(theirLogId).orElseThrow();
        assertThat(theirs.getAmount()).isEqualTo(25.0);
        assertThat(stockOf(OTHER)).isEqualTo(100.0);
        assertThat(stockOf(TENANT)).isEqualTo(100.0);
    }

    @Test
    void readingFeedLogsKeepsItsSessionAndShowsOnlyTheFarmsOwn() throws Exception {
        switchedOn(false);
        logFeeding(null);

        mockMvc.perform(signedIn(get("/api/feed-logs")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].batchId", is("batch-1")));
    }

    @Test
    void localStockAndOrdersAreRefusedOnceSwitchedOn() throws Exception {
        switchedOn(true);

        mockMvc.perform(signedIn(post("/api/feed-stock")).contentType(MediaType.APPLICATION_JSON)
                        .content(NEW_STOCK))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message", is("Your company's feed stock and orders are kept by the "
                        + "feed warehouse")));
        mockMvc.perform(signedIn(delete("/api/feed-orders/x")))
                .andExpect(status().isBadRequest());
        // Reading stays as it was
        mockMvc.perform(signedIn(get("/api/feed-stock"))).andExpect(status().isOk());

        assertThat(connectionsDuringCalls).isNotEmpty().containsOnly(0);
        assertThat(feedStocks.findAll()).extracting(FeedStock::getFeedType).containsOnly(FEED);
    }

    /** Suppliers are also the farm's fish seed vendors, so the warehouse does not take them over. */
    @Test
    void suppliersAreStillWrittenOnceSwitchedOn() throws Exception {
        switchedOn(true);

        String body = mockMvc.perform(signedIn(post("/api/suppliers")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"id\":\"supplier-1\",\"name\":\"Acme\"}"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String id = com.jayway.jsonpath.JsonPath.read(body, "$.id");
        mockMvc.perform(signedIn(put("/api/suppliers/" + id)).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Acme Seeds\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name", is("Acme Seeds")));
        mockMvc.perform(signedIn(delete("/api/suppliers/" + id))).andExpect(status().isOk());
    }

    @Test
    void localStockIsWrittenAsBeforeWhenNotSwitchedOn() throws Exception {
        switchedOn(false);

        mockMvc.perform(signedIn(post("/api/feed-stock")).contentType(MediaType.APPLICATION_JSON)
                        .content(NEW_STOCK))
                .andExpect(status().isOk());

        assertThat(feedStocks.findAll()).extracting(FeedStock::getFeedType).contains("Starter");
    }

    private String logFeeding(String key) throws Exception {
        MockHttpServletRequestBuilder request = signedIn(post("/api/feed-logs"))
                .contentType(MediaType.APPLICATION_JSON).content(feeding(40));
        if (key != null) {
            request.header("Idempotency-Key", key);
        }
        String body = mockMvc.perform(request)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.amount", is(40.0)))
                .andReturn().getResponse().getContentAsString();
        return com.jayway.jsonpath.JsonPath.read(body, "$.id");
    }

    private void switchedOn(boolean on) {
        jdbcTemplate.execute("TRUNCATE feed_company_statuses");
        when(warehouse.me()).thenAnswer(call -> observe(on ? CompanyFeedStatusService.ACTIVE
                : CompanyFeedStatusService.ENROLLED));
    }

    private double stockOf(String tenant) {
        return jdbcTemplate.queryForObject("SELECT current_stock FROM feed_stock WHERE tenant_id = ? AND feed_type = ?",
                Double.class, tenant, FEED);
    }

    private static String feeding(double kg) {
        return "{\"batchId\":\"batch-1\",\"date\":\"" + LocalDate.now() + "\",\"feedType\":\"" + FEED
                + "\",\"amount\":" + kg + ",\"time\":\"07:00\"}";
    }

    private <T> T observe(T answer) {
        connectionsDuringCalls.add(((HikariDataSource) dataSource).getHikariPoolMXBean().getActiveConnections());
        sessionDuringCalls.add(TransactionSynchronizationManager.hasResource(entityManagerFactory));
        return answer;
    }

    private static MockHttpServletRequestBuilder signedIn(MockHttpServletRequestBuilder request) {
        return request.with(jwt().jwt(token -> token.claim("tenant_id", TENANT))
                .authorities(new SimpleGrantedAuthority("ROLE_feeder")));
    }
}
