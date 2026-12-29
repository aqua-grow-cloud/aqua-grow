package com.aquagrow.api.service;

import com.aquagrow.api.dto.FeedAccessChangeRequest;
import com.aquagrow.api.dto.FeedAccessOverview;
import com.aquagrow.api.dto.FeedAccessRequest;
import com.aquagrow.api.dto.FeedAccessView;
import com.aquagrow.api.exception.BusinessException;
import com.aquagrow.api.exception.WarehouseRefusalException;
import com.aquagrow.api.exception.WarehouseUnavailableException;
import com.aquagrow.api.model.Batch;
import com.aquagrow.api.model.CultivationType;
import com.aquagrow.api.model.FeedAccessLink;
import com.aquagrow.api.model.FishSeed;
import com.aquagrow.api.model.FishStockBalance;
import com.aquagrow.api.model.FishType;
import com.aquagrow.api.model.HarvestLog;
import com.aquagrow.api.model.Pond;
import com.aquagrow.api.repository.BatchRepository;
import com.aquagrow.api.repository.FeedAccessLinkRepository;
import com.aquagrow.api.repository.FishStockBalanceRepository;
import com.aquagrow.api.repository.FishTypeRepository;
import com.aquagrow.api.repository.PondRepository;
import com.aquagrow.api.security.TenantContext;
import com.aquagrow.api.support.PostgresTest;
import com.aquagrow.api.warehouse.CompanyFeedStatusService;
import com.aquagrow.api.warehouse.FeedAccessCloseJob;
import com.aquagrow.warehouse.contract.WarehouseApi;
import com.aquagrow.api.warehouse.WarehouseClient;
import com.aquagrow.api.warehouse.WarehouseProperties;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import tools.jackson.databind.json.JsonMapper;

import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** Access to warehouse feed, checked against a real database with the warehouse mocked. */
@PostgresTest
@Import({FeedAccessService.class, CompanyFeedStatusService.class, FeedAccessCloseJob.class, HarvestService.class,
        BatchService.class, FishStockBalanceService.class, FeedAccessServiceTest.Config.class})
@TestPropertySource(properties = "warehouse.url=http://warehouse.test")
class FeedAccessServiceTest {

    private static final String TENANT = "tenant-1";
    private static final String COMPANY = "company-1";
    private static final JsonMapper JSON = JsonMapper.builder().build();

    @TestConfiguration
    @EnableConfigurationProperties(WarehouseProperties.class)
    static class Config {
    }

    @Autowired private FeedAccessService service;
    @Autowired private FeedAccessCloseJob closeJob;
    @Autowired private HarvestService harvestService;
    @Autowired private WarehouseProperties properties;
    @Autowired private FeedAccessLinkRepository links;
    @Autowired private BatchRepository batchRepository;
    @Autowired private PondRepository pondRepository;
    @Autowired private FishTypeRepository fishTypeRepository;
    @Autowired private FishStockBalanceRepository balanceRepository;
    @Autowired private JdbcTemplate jdbcTemplate;
    @Autowired private BatchService batchService;
    @Autowired private PlatformTransactionManager transactionManager;
    @MockitoBean private WarehouseClient warehouse;

    private String northId;
    private String southId;
    private String tilapiaId;
    private String catfishId;
    private String batchId;

    @BeforeEach
    void setUp() {
        jdbcTemplate.execute("TRUNCATE feed_access_links, feed_company_statuses, harvest_logs, fish_stock_events, "
                + "fish_stock_balances, fish_seeds, batches, ponds, fish_types CASCADE");
        properties.setUrl("http://warehouse.test");
        properties.setConnectTimeout(Duration.ofSeconds(3));
        properties.setReadTimeout(Duration.ofSeconds(10));
        signIn(TENANT, COMPANY);
        northId = pond("North");
        southId = pond("South");
        tilapiaId = fishType("Tilapia");
        catfishId = fishType("Catfish");
        batchId = batch("Batch 7", TENANT, seed(southId, tilapiaId), seed(northId, catfishId));
        when(warehouse.requestAccess(anyString(), anyString()))
                .thenAnswer(call -> access("a-" + call.getArgument(0), "PENDING", batchId, TENANT));
        when(warehouse.me()).thenReturn("ENROLLED");
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    @Test
    void askingToEnrolShowsAtOnceThoughTheStatusWasJustChecked() {
        when(warehouse.me()).thenReturn("NOT_ENROLLED");
        assertThat(service.overview(null).companyStatus()).isEqualTo("NOT_ENROLLED");
        when(warehouse.requestEnrolment("Blue Farm")).thenReturn("REQUESTED");

        FeedAccessOverview asked = service.requestEnrolment("Blue Farm");

        assertThat(asked.companyStatus()).isEqualTo("REQUESTED");
        assertThat(service.overview(null).companyStatus()).isEqualTo("REQUESTED");
    }

    @Test
    void aCompanyThatOnlyAskedOrWasRejectedIsNotEnrolled() {
        for (String status : List.of("REQUESTED", "REJECTED")) {
            jdbcTemplate.execute("TRUNCATE feed_company_statuses");
            when(warehouse.me()).thenReturn(status);

            FeedAccessOverview overview = service.overview(null);

            assertThat(overview.companyStatus()).isEqualTo(status);
            assertThat(overview.enrolled()).isFalse();
            assertThat(overview.switchedOn()).isFalse();
            assertThat(overview.availability()).isEmpty();
        }
        verify(warehouse, never()).availability();
        verify(warehouse, never()).myAccesses();
    }

    @Test
    void askingToEnrolNeedsAWarehouse() {
        properties.setUrl("");

        assertThatThrownBy(() -> service.requestEnrolment("Blue Farm")).isInstanceOf(BusinessException.class);
        verify(warehouse, never()).requestEnrolment(anyString());
    }

    @Test
    void batchAndPondNamesAreReadFromTheApisOwnRecords() throws Exception {
        FeedAccessView view = service.request("k-1", request(batchId));

        ArgumentCaptor<String> body = ArgumentCaptor.forClass(String.class);
        verify(warehouse).requestAccess(eq("k-1"), body.capture());
        WarehouseApi.AccessRequest sent = JSON.readValue(body.getValue(), WarehouseApi.AccessRequest.class);
        assertThat(sent.batchId()).isEqualTo(batchId);
        assertThat(sent.batchName()).isEqualTo("Batch 7");
        assertThat(sent.pondNames()).containsExactly("North", "South");
        assertThat(sent.feedTypes()).containsExactly("Grower 3mm");
        assertThat(view.id()).isEqualTo("a-k-1");
        assertThat(links.findAll()).singleElement().satisfies(link -> {
            assertThat(link.getAccessId()).isEqualTo("a-k-1");
            assertThat(link.getCompanyId()).isEqualTo(COMPANY);
            assertThat(link.getTenantId()).isEqualTo(TENANT);
        });
    }

    @Test
    void aRetryWithTheSameKeySendsIdenticalBytesEvenIfTheBatchWasRenamed() {
        when(warehouse.requestAccess(anyString(), anyString()))
                .thenThrow(new WarehouseUnavailableException())
                .thenAnswer(call -> access("a-1", "PENDING", batchId, TENANT));
        assertThatThrownBy(() -> service.request("k-1", request(batchId)))
                .isInstanceOf(WarehouseUnavailableException.class);
        jdbcTemplate.update("UPDATE batches SET name = 'Renamed' WHERE id = ?", batchId);

        service.request("k-1", request(batchId));

        ArgumentCaptor<String> bodies = ArgumentCaptor.forClass(String.class);
        verify(warehouse, times(2)).requestAccess(eq("k-1"), bodies.capture());
        assertThat(bodies.getAllValues().get(1)).isEqualTo(bodies.getAllValues().get(0)).contains("Batch 7");
        assertThat(links.findAll()).hasSize(1);
    }

    @Test
    void aLostAnswerIsReplayedWithTheApisOwnKeyWhenTheBrowserSendsANewOne() {
        loseTheFirstAnswer();
        assertThatThrownBy(() -> service.request("k-1", request(batchId)))
                .isInstanceOf(WarehouseUnavailableException.class);

        FeedAccessView view = service.request("k-2", request(batchId));

        assertThat(view.id()).isEqualTo("a-k-1");
        ArgumentCaptor<String> bodies = ArgumentCaptor.forClass(String.class);
        verify(warehouse, times(2)).requestAccess(eq("k-1"), bodies.capture());
        assertThat(bodies.getAllValues().get(1)).isEqualTo(bodies.getAllValues().get(0));
        verify(warehouse, never()).requestAccess(eq("k-2"), anyString());
        assertThat(links.findAll()).singleElement()
                .satisfies(link -> assertThat(link.getAccessId()).isEqualTo("a-k-1"));
    }

    @Test
    void aLostAnswerDoesNotStrandADifferentNewRequest() {
        loseTheFirstAnswer();
        assertThatThrownBy(() -> service.request("k-1", request(batchId)))
                .isInstanceOf(WarehouseUnavailableException.class);
        when(warehouse.requestAccess(eq("k-2"), anyString()))
                .thenThrow(new WarehouseRefusalException(400, "This batch already has an open request for feed"));
        FeedAccessRequest other = new FeedAccessRequest(batchId, List.of("Starter"), new BigDecimal("50"),
                LocalDate.of(2026, 12, 20), LocalDate.of(2027, 3, 1));

        // The warehouse decides about the new request, and the replayed one is known to api again
        assertThatThrownBy(() -> service.request("k-2", other))
                .hasMessage("This batch already has an open request for feed");
        assertThat(links.findAll()).singleElement()
                .satisfies(link -> assertThat(link.getAccessId()).isEqualTo("a-k-1"));
    }

    @Test
    void theOverviewReplaysALostAnswer() {
        loseTheFirstAnswer();
        assertThatThrownBy(() -> service.request("k-1", request(batchId)))
                .isInstanceOf(WarehouseUnavailableException.class);
        when(warehouse.myAccesses()).thenReturn(List.of(access("a-k-1", "PENDING", batchId, TENANT)));

        assertThat(service.overview(null).accesses()).extracting(FeedAccessView::id).containsExactly("a-k-1");

        assertThat(links.findAll().getFirst().getAccessId()).isEqualTo("a-k-1");
    }

    @Test
    void theTokenIsCollectedAfterReplayingALostAnswer() {
        loseTheFirstAnswer();
        assertThatThrownBy(() -> service.request("k-1", request(batchId)))
                .isInstanceOf(WarehouseUnavailableException.class);
        when(warehouse.collectToken("a-k-1")).thenReturn("tok-1");

        assertThat(service.tokenFor(batchId)).isEqualTo("tok-1");
    }

    @Test
    void aReplayTheWarehouseRefusesIsDropped() {
        loseTheFirstAnswer();
        assertThatThrownBy(() -> service.request("k-1", request(batchId)))
                .isInstanceOf(WarehouseUnavailableException.class);
        when(warehouse.requestAccess(eq("k-1"), anyString()))
                .thenThrow(new WarehouseRefusalException(400, "Your company is suspended from the warehouse"));
        when(warehouse.myAccesses()).thenReturn(List.of());

        service.overview(null);

        assertThat(links.findAll()).isEmpty();
    }

    @Test
    void aReplayAnsweredWithoutADecisionKeepsTheOnlyCopyOfTheRequest() {
        loseTheFirstAnswer();
        assertThatThrownBy(() -> service.request("k-1", request(batchId)))
                .isInstanceOf(WarehouseUnavailableException.class);
        String body = links.findAll().getFirst().getRequestBody();

        for (BusinessException undecided : List.of(
                new WarehouseRefusalException(401, "Unauthorized"),
                new WarehouseRefusalException(403, "This action is not allowed"),
                new WarehouseRefusalException(404, "Not found"),
                new WarehouseRefusalException(408, "Timeout"),
                new WarehouseRefusalException(409, "This clashes with another change. Refresh and try again."),
                new WarehouseRefusalException(429, "Too many requests"),
                new BusinessException("Sign in to use the feed warehouse"))) {
            when(warehouse.requestAccess(eq("k-1"), anyString())).thenThrow(undecided);

            assertThatThrownBy(() -> service.tokenFor(batchId)).isSameAs(undecided);
            service.overview(null);

            assertThat(links.findAll()).as(undecided.getMessage()).singleElement().satisfies(link -> {
                assertThat(link.getRequestKey()).isEqualTo("k-1");
                assertThat(link.getRequestBody()).isEqualTo(body);
                assertThat(link.getAccessId()).isNull();
            });
        }
    }

    @Test
    void aKeyTheWarehouseKnowsForAnotherRequestIsDropped() {
        loseTheFirstAnswer();
        assertThatThrownBy(() -> service.request("k-1", request(batchId)))
                .isInstanceOf(WarehouseUnavailableException.class);
        when(warehouse.requestAccess(eq("k-1"), anyString()))
                .thenThrow(new WarehouseRefusalException(422, "This Idempotency-Key was used for another request"));
        when(warehouse.myAccesses()).thenReturn(List.of());

        service.overview(null);

        assertThat(links.findAll()).isEmpty();
    }

    @Test
    void aRequestAnsweredWithoutADecisionIsKept() {
        when(warehouse.requestAccess(eq("k-1"), anyString()))
                .thenThrow(new WarehouseRefusalException(429, "Too many requests"));

        assertThatThrownBy(() -> service.request("k-1", request(batchId))).hasMessage("Too many requests");

        assertThat(links.findAll()).singleElement()
                .satisfies(link -> assertThat(link.getRequestKey()).isEqualTo("k-1"));
    }

    @Test
    void anAnswerForALinkRemovedMeanwhileIsStillKept() {
        when(warehouse.requestAccess(eq("k-1"), anyString())).thenAnswer(call -> {
            jdbcTemplate.update("DELETE FROM feed_access_links");
            return access("a-k-1", "PENDING", batchId, TENANT);
        });

        FeedAccessView view = service.request("k-1", request(batchId));

        assertThat(view.id()).isEqualTo("a-k-1");
        assertThat(links.findAll()).singleElement().satisfies(link -> {
            assertThat(link.getAccessId()).isEqualTo("a-k-1");
            assertThat(link.getRequestKey()).isEqualTo("k-1");
        });
    }

    @Test
    void theTokenIsNotFetchedInsideATransaction() {
        service.request("k-1", request(batchId));

        assertThatThrownBy(() -> new TransactionTemplate(transactionManager)
                .executeWithoutResult(status -> service.tokenFor(batchId)))
                .isInstanceOf(IllegalStateException.class);
        verify(warehouse, never()).collectToken(anyString());
    }

    @Test
    void waitingForAnotherCallersTokenIsBounded() {
        service.request("k-1", request(batchId));
        properties.setConnectTimeout(Duration.ofMillis(100));
        properties.setReadTimeout(Duration.ofMillis(200));
        holdTheClaimElsewhere();

        long started = System.nanoTime();
        assertThatThrownBy(() -> service.tokenFor(batchId)).isInstanceOf(BusinessException.class)
                .hasMessageContaining("still being collected")
                .matches(e -> ((BusinessException) e).isRetryable());

        assertThat(Duration.ofNanos(System.nanoTime() - started)).isLessThan(Duration.ofSeconds(5));
        verify(warehouse, never()).collectToken(anyString());
    }

    @Test
    void waitingStopsWhenTheAccessIsClosed() throws Exception {
        service.request("k-1", request(batchId));
        holdTheClaimElsewhere();
        ExecutorService pool = Executors.newSingleThreadExecutor();
        try {
            long started = System.nanoTime();
            Future<String> waiting = pool.submit(() -> {
                signIn(TENANT, COMPANY);
                try {
                    return service.tokenFor(batchId);
                } finally {
                    TenantContext.clear();
                }
            });
            Thread.sleep(500);
            jdbcTemplate.update("UPDATE feed_access_links SET closed_at = now()");

            assertThatThrownBy(() -> waiting.get(10, TimeUnit.SECONDS)).hasCauseInstanceOf(BusinessException.class)
                    .hasMessageContaining("closed");
            assertThat(Duration.ofNanos(System.nanoTime() - started)).isLessThan(Duration.ofSeconds(3));
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void aNewSeedTakesBackTheCloseMark() {
        service.request("k-1", request(batchId));
        finalHarvest(southId, tilapiaId);
        finalHarvest(northId, catfishId);
        assertThat(links.findAll().getFirst().getCloseRequestedAt()).isNotNull();

        batchService.addFishSeed(batchId, seed(northId, tilapiaId));

        assertThat(links.findAll().getFirst().getCloseRequestedAt()).isNull();
    }

    @Test
    void aKeyUsedForAnotherRequestIsRefused() {
        service.request("k-1", request(batchId));

        FeedAccessRequest other = new FeedAccessRequest(batchId, List.of("Starter"), new BigDecimal("50"),
                LocalDate.of(2026, 12, 20), LocalDate.of(2027, 3, 1));
        assertThatThrownBy(() -> service.request("k-1", other)).isInstanceOf(BusinessException.class);
        verify(warehouse, times(1)).requestAccess(anyString(), anyString());
    }

    @Test
    void aRefusedRequestIsNotKept() {
        when(warehouse.requestAccess(anyString(), anyString()))
                .thenThrow(new WarehouseRefusalException(400, "This batch already has an open request for feed"));

        assertThatThrownBy(() -> service.request("k-1", request(batchId)))
                .hasMessage("This batch already has an open request for feed");

        assertThat(links.findAll()).isEmpty();
    }

    @Test
    void anotherFarmsBatchCannotAskForFeed() {
        String theirs = batch("Theirs", "tenant-2", seed(northId, tilapiaId));

        assertThatThrownBy(() -> service.request("k-1", request(theirs))).isInstanceOf(RuntimeException.class);
        verify(warehouse, never()).requestAccess(anyString(), anyString());
    }

    @Test
    void aFinishedBatchCannotAskForFeed() {
        jdbcTemplate.update("UPDATE fish_seeds SET status = 'Harvested'");

        assertThatThrownBy(() -> service.request("k-1", request(batchId))).isInstanceOf(BusinessException.class);
        verify(warehouse, never()).requestAccess(anyString(), anyString());
    }

    @Test
    void theTokenIsCollectedOnFirstUseAndKept() {
        service.request("k-1", request(batchId));
        when(warehouse.collectToken("a-k-1")).thenReturn("tok-SECRET");

        assertThat(service.tokenFor(batchId)).isEqualTo("tok-SECRET");
        assertThat(service.tokenFor(batchId)).isEqualTo("tok-SECRET");

        verify(warehouse, times(1)).collectToken("a-k-1");
    }

    @Test
    void twoRacingRequestsCollectTheTokenOnce() throws Exception {
        service.request("k-1", request(batchId));
        AtomicInteger collected = new AtomicInteger();
        when(warehouse.collectToken("a-k-1")).thenAnswer(call -> {
            Thread.sleep(400);
            return "tok-" + collected.incrementAndGet();
        });

        CountDownLatch start = new CountDownLatch(1);
        Callable<String> collect = () -> {
            signIn(TENANT, COMPANY);
            try {
                start.await();
                return service.tokenFor(batchId);
            } finally {
                TenantContext.clear();
            }
        };
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<String> first = pool.submit(collect);
            Future<String> second = pool.submit(collect);
            start.countDown();
            assertThat(first.get(10, TimeUnit.SECONDS)).isEqualTo("tok-1");
            assertThat(second.get(10, TimeUnit.SECONDS)).isEqualTo("tok-1");
        } finally {
            pool.shutdownNow();
        }
        verify(warehouse, times(1)).collectToken("a-k-1");
    }

    @Test
    void aFailedCollectionCanBeTriedAgainAtOnce() {
        service.request("k-1", request(batchId));
        when(warehouse.collectToken("a-k-1"))
                .thenThrow(new WarehouseUnavailableException())
                .thenReturn("tok-2");

        assertThatThrownBy(() -> service.tokenFor(batchId)).isInstanceOf(WarehouseUnavailableException.class);
        assertThat(service.tokenFor(batchId)).isEqualTo("tok-2");
    }

    @Test
    void theTokenNeverAppearsInAnyJsonResponse() throws Exception {
        FeedAccessView created = service.request("k-1", request(batchId));
        when(warehouse.collectToken("a-k-1")).thenReturn("tok-SECRET");
        service.tokenFor(batchId);
        when(warehouse.myAccesses()).thenReturn(List.of(access("a-k-1", "APPROVED", batchId, TENANT)));
        when(warehouse.availability()).thenReturn(List.of(new WarehouseApi.Availability("Grower 3mm",
                new BigDecimal("500"))));

        FeedAccessOverview overview = service.overview(null);

        assertThat(overview.accesses()).singleElement().satisfies(view -> assertThat(view.tokenHeld()).isTrue());
        FeedAccessLink link = links.findAll().getFirst();
        assertThat(link.getFeedToken()).isEqualTo("tok-SECRET");
        for (Object response : List.of(created, overview, link)) {
            assertThat(JSON.writeValueAsString(response)).doesNotContain("tok-SECRET");
        }
        assertThat(link.toString()).doesNotContain("tok-SECRET");
    }

    @Test
    void theOverviewShowsOnlyThisAccountsRequestsWithTheCompanysAvailability() {
        service.request("k-1", request(batchId));
        when(warehouse.me()).thenReturn("ACTIVE");
        when(warehouse.myAccesses()).thenReturn(List.of(
                access("a-k-1", "APPROVED", batchId, TENANT),
                access("a-other", "PENDING", "their-batch", "branch-2")));
        when(warehouse.availability()).thenReturn(List.of(new WarehouseApi.Availability("Grower 3mm",
                new BigDecimal("500"))));

        FeedAccessOverview overview = service.overview(null);

        assertThat(overview.configured()).isTrue();
        assertThat(overview.reachable()).isTrue();
        assertThat(overview.companyStatus()).isEqualTo("ACTIVE");
        assertThat(overview.enrolled()).isTrue();
        assertThat(overview.switchedOn()).isTrue();
        assertThat(overview.availability()).singleElement()
                .satisfies(row -> assertThat(row.availableKg()).isEqualByComparingTo("500"));
        assertThat(overview.accesses()).extracting(FeedAccessView::id).containsExactly("a-k-1");
        assertThat(service.overview("another-batch").accesses()).isEmpty();
    }

    @Test
    void aSuspendedCompanyIsEnrolledButNotSwitchedOnAndHasNoAvailability() {
        when(warehouse.me()).thenReturn("SUSPENDED");
        when(warehouse.myAccesses()).thenReturn(List.of());

        FeedAccessOverview overview = service.overview(null);

        assertThat(overview.switchedOn()).isFalse();
        assertThat(overview.enrolled()).isTrue();
        assertThat(overview.availability()).isEmpty();
        verify(warehouse, never()).availability();
    }

    @Test
    void theOverviewSaysSoWhenTheWarehouseIsDown() {
        when(warehouse.me()).thenReturn("ACTIVE");
        service.overview(null);
        jdbcTemplate.update("UPDATE feed_company_statuses SET checked_at = checked_at - interval '61 seconds'");
        when(warehouse.me()).thenThrow(new WarehouseUnavailableException());
        when(warehouse.myAccesses()).thenThrow(new WarehouseUnavailableException());

        FeedAccessOverview overview = service.overview(null);

        assertThat(overview.reachable()).isFalse();
        assertThat(overview.switchedOn()).isTrue();
        assertThat(overview.accesses()).isEmpty();
    }

    @Test
    void withoutAWarehouseTheOverviewIsEmptyAndNothingIsCalled() {
        properties.setUrl(null);

        FeedAccessOverview overview = service.overview(null);

        assertThat(overview.configured()).isFalse();
        assertThat(overview.switchedOn()).isFalse();
        assertThatThrownBy(() -> service.request("k-1", request(batchId))).isInstanceOf(BusinessException.class);
        closeJob.closeFinishedBatches();
        verifyNoInteractions(warehouse);
    }

    @Test
    void harvestingTheLastSeedClosesTheAccess() {
        service.request("k-1", request(batchId));

        finalHarvest(southId, tilapiaId);
        closeJob.closeFinishedBatches();
        verify(warehouse, never()).systemCloseAccess(anyString(), anyString());

        finalHarvest(northId, catfishId);
        assertThat(links.findAll().getFirst().getCloseRequestedAt()).isNotNull();
        closeJob.closeFinishedBatches();

        verify(warehouse).systemCloseAccess(COMPANY, "a-k-1");
        assertThat(links.findAll().getFirst().getClosedAt()).isNotNull();
        closeJob.closeFinishedBatches();
        verify(warehouse, times(1)).systemCloseAccess(anyString(), anyString());
    }

    @Test
    void aFailingCloseDoesNotFailTheHarvestAndIsRetried() {
        service.request("k-1", request(batchId));
        when(warehouse.systemCloseAccess(anyString(), anyString()))
                .thenThrow(new WarehouseUnavailableException())
                .thenReturn(access("a-k-1", "CLOSED", batchId, TENANT));

        finalHarvest(southId, tilapiaId);
        finalHarvest(northId, catfishId);
        TenantContext.clear();
        closeJob.closeFinishedBatches();
        assertThat(links.findAll().getFirst().getClosedAt()).isNull();

        closeJob.closeFinishedBatches();

        verify(warehouse, times(2)).systemCloseAccess(COMPANY, "a-k-1");
        assertThat(links.findAll().getFirst().getClosedAt()).isNotNull();
        assertThat(links.findAll().getFirst().getFeedToken()).isNull();
    }

    @Test
    void anUndoneHarvestIsNotClosed() {
        service.request("k-1", request(batchId));
        finalHarvest(southId, tilapiaId);
        String last = finalHarvest(northId, catfishId);

        harvestService.deleteHarvestLog(last);
        TenantContext.clear();
        closeJob.closeFinishedBatches();

        verify(warehouse, never()).systemCloseAccess(anyString(), anyString());
        assertThat(links.findAll().getFirst().getCloseRequestedAt()).isNull();
    }

    @Test
    void theCloseJobSeesEveryFarmAndNamesEachOnesCompany() {
        service.request("k-1", request(batchId));
        signIn("tenant-2", null);
        String theirs = batch("Theirs", "tenant-2", seed(theirPond(), tilapiaId));
        when(warehouse.requestAccess(anyString(), anyString()))
                .thenAnswer(call -> access("a-theirs", "PENDING", theirs, "tenant-2"));
        service.request("k-1", request(theirs));
        jdbcTemplate.update("UPDATE fish_seeds SET status = 'Harvested'");
        jdbcTemplate.update("UPDATE feed_access_links SET close_requested_at = now()");
        TenantContext.clear();

        closeJob.closeFinishedBatches();

        verify(warehouse).systemCloseAccess(COMPANY, "a-k-1");
        verify(warehouse).systemCloseAccess("tenant-2", "a-theirs");
        assertThat(TenantContext.getTenantId()).isNull();
    }

    // ---- Changing ----

    @Test
    void aChangeIsPassedOnWithItsKey() {
        service.request("k-1", request(batchId));
        when(warehouse.changeAccess(anyString(), anyString(), any())).thenReturn(pendingChange());

        WarehouseApi.AccessChange change = service.change("c-1", "a-k-1", change());

        assertThat(change).isEqualTo(pendingChange());
        verify(warehouse).changeAccess("c-1", "a-k-1", new WarehouseApi.AccessChangeRequest(
                List.of("Grower 3mm"), new BigDecimal("280"), LocalDate.of(2027, 3, 31)));
    }

    @Test
    void aFinishedBatchCannotChangeItsAccess() {
        service.request("k-1", request(batchId));
        jdbcTemplate.update("UPDATE fish_seeds SET status = 'Harvested'");

        assertThatThrownBy(() -> service.change("c-1", "a-k-1", change())).isInstanceOf(BusinessException.class)
                .hasMessageContaining("finished");
        verify(warehouse, never()).changeAccess(anyString(), anyString(), any());
    }

    @Test
    void anAccessBeingClosedCannotBeChanged() {
        service.request("k-1", request(batchId));
        jdbcTemplate.update("UPDATE feed_access_links SET close_requested_at = now()");

        assertThatThrownBy(() -> service.change("c-1", "a-k-1", change())).isInstanceOf(BusinessException.class)
                .hasMessageContaining("closed");
        verify(warehouse, never()).changeAccess(anyString(), anyString(), any());
    }

    @Test
    void anotherFarmsAccessCannotBeChanged() {
        service.request("k-1", request(batchId));
        signIn("tenant-2", COMPANY);

        assertThatThrownBy(() -> service.change("c-1", "a-k-1", change())).isInstanceOf(BusinessException.class)
                .hasMessage("There is no such access request");
        verify(warehouse, never()).changeAccess(anyString(), anyString(), any());
    }

    @Test
    void aRefusedChangePassesTheWarehousesMessageOn() {
        service.request("k-1", request(batchId));
        when(warehouse.changeAccess(anyString(), anyString(), any()))
                .thenThrow(new WarehouseRefusalException(400, "Change at least one value"));

        assertThatThrownBy(() -> service.change("c-1", "a-k-1", change()))
                .isInstanceOf(WarehouseRefusalException.class).hasMessage("Change at least one value");
    }

    @Test
    void theOverviewShowsAChangeWhoseAnswerWasLost() {
        service.request("k-1", request(batchId));
        when(warehouse.changeAccess(anyString(), anyString(), any())).thenThrow(new WarehouseUnavailableException());
        assertThatThrownBy(() -> service.change("c-1", "a-k-1", change()))
                .isInstanceOf(WarehouseUnavailableException.class);
        LocalDate lastEntry = LocalDate.of(2027, 3, 4);
        when(warehouse.myAccesses()).thenReturn(List.of(new WarehouseApi.Access("a-k-1", COMPANY, null, TENANT,
                batchId, "Batch 7", List.of("North"), List.of("Grower 3mm"), new BigDecimal("100"),
                LocalDate.of(2026, 12, 20), LocalDate.of(2027, 3, 1), List.of("Grower 3mm"), new BigDecimal("100"),
                LocalDate.of(2026, 12, 20), LocalDate.of(2027, 3, 1), "APPROVED", false, true, Instant.now(), null,
                lastEntry, true, true, pendingChange())));

        assertThat(service.overview(batchId).accesses()).singleElement().satisfies(access -> {
            assertThat(access.latestChange()).isEqualTo(pendingChange());
            assertThat(access.lateEntryUntil()).isEqualTo(lastEntry);
            assertThat(access.drawable()).isTrue();
            assertThat(access.changeable()).isTrue();
        });
    }

    private static FeedAccessChangeRequest change() {
        return new FeedAccessChangeRequest(List.of("Grower 3mm"), new BigDecimal("280"), LocalDate.of(2027, 3, 31));
    }

    private static WarehouseApi.AccessChange pendingChange() {
        return new WarehouseApi.AccessChange("c1", "a-k-1", List.of("Grower 3mm"), new BigDecimal("280"),
                LocalDate.of(2027, 3, 31), "PENDING", Instant.parse("2026-12-27T08:00:00Z"), null);
    }

    private void loseTheFirstAnswer() {
        AtomicInteger calls = new AtomicInteger();
        when(warehouse.requestAccess(eq("k-1"), anyString())).thenAnswer(call -> {
            if (calls.getAndIncrement() == 0) {
                // The warehouse made the request, but its answer never arrived
                throw new WarehouseUnavailableException();
            }
            return access("a-k-1", "PENDING", batchId, TENANT);
        });
    }

    private void holdTheClaimElsewhere() {
        jdbcTemplate.update("UPDATE feed_access_links SET token_claim = 'someone-else', "
                + "token_claimed_until = now() + interval '1 hour'");
    }

    private String finalHarvest(String pondId, String fishTypeId) {
        signIn(TENANT, COMPANY);
        return harvestService.recordHarvest(HarvestLog.builder()
                .pondId(pondId).batchId(batchId).fishTypeId(fishTypeId).date(LocalDate.now())
                .count(10).biomassWeight(10.0).basicRate(100.0).isFinal(true).build()).getId();
    }

    private static FeedAccessRequest request(String batchId) {
        return new FeedAccessRequest(batchId, List.of("Grower 3mm"), new BigDecimal("100"),
                LocalDate.of(2026, 12, 20), LocalDate.of(2027, 3, 1));
    }

    private static WarehouseApi.Access access(String id, String status, String batchId, String accountId) {
        return new WarehouseApi.Access(id, COMPANY, null, accountId, batchId, "Batch 7", List.of("North", "South"),
                List.of("Grower 3mm"), new BigDecimal("100"), LocalDate.of(2026, 12, 20), LocalDate.of(2027, 3, 1),
                List.of(), null, null, null, status, false, false, Instant.now(), null, null, null,
                null, null);
    }

    private static void signIn(String tenant, String parent) {
        TenantContext.clear();
        TenantContext.setTenantId(tenant);
        if (parent != null) {
            TenantContext.setParentTenantId(parent);
        }
    }

    private String pond(String name) {
        return pondRepository.save(Pond.builder().name(name).status("Active").tenantId(TENANT).build()).getId();
    }

    private String fishType(String name) {
        String id = fishTypeRepository.save(FishType.builder()
                .name(name).cultivationType(CultivationType.SHRIMP).tenantId(TENANT).build()).getId();
        return id;
    }

    private FishSeed seed(String pondId, String fishTypeId) {
        return FishSeed.builder().pondId(pondId).fishTypeId(fishTypeId).quantity(100).date(LocalDate.now())
                .status("Active").build();
    }

    private String batch(String name, String tenant, FishSeed... seeds) {
        String previous = TenantContext.getTenantId();
        String previousParent = TenantContext.getParentTenantId();
        signIn(tenant, null);
        List<FishSeed> list = new ArrayList<>();
        for (FishSeed seed : seeds) {
            seed.setTenantId(tenant);
            list.add(seed);
            balanceRepository.save(FishStockBalance.builder()
                    .tenantId(tenant).pondId(seed.getPondId()).fishTypeId(seed.getFishTypeId()).balance(100).build());
        }
        String id = batchRepository.save(Batch.builder().name(name).tenantId(tenant).stockingDate(LocalDate.now())
                .fishSeeds(list).build()).getId();
        signIn(previous, previousParent);
        return id;
    }

    private String theirPond() {
        return pondRepository.save(Pond.builder().name("Theirs").status("Active").tenantId("tenant-2").build())
                .getId();
    }
}
