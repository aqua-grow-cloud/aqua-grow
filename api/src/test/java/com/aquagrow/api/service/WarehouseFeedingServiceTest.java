package com.aquagrow.api.service;

import com.aquagrow.api.dto.BulkFeedLogRequest;
import com.aquagrow.api.dto.BulkFeedLogResponse;
import com.aquagrow.api.exception.BusinessException;
import com.aquagrow.api.exception.WarehouseRefusalException;
import com.aquagrow.api.exception.WarehouseUnavailableException;
import com.aquagrow.api.model.FeedAccessLink;
import com.aquagrow.api.model.FeedDraw;
import com.aquagrow.api.model.FeedLog;
import com.aquagrow.api.model.FeedLogIssue;
import com.aquagrow.api.model.FeedReturn;
import com.aquagrow.api.model.FeedStock;
import com.aquagrow.api.repository.FeedAccessLinkRepository;
import com.aquagrow.api.repository.FeedDrawRepository;
import com.aquagrow.api.repository.FeedLogIssueRepository;
import com.aquagrow.api.repository.FeedLogRepository;
import com.aquagrow.api.repository.FeedReturnRepository;
import com.aquagrow.api.repository.FeedStockRepository;
import com.aquagrow.api.security.TenantContext;
import com.aquagrow.api.security.TenantIsolationException;
import com.aquagrow.api.support.PostgresTest;
import com.aquagrow.api.warehouse.CompanyFeedStatusService;
import com.aquagrow.warehouse.contract.WarehouseApi;
import com.aquagrow.api.warehouse.WarehouseClient;
import com.aquagrow.api.warehouse.WarehouseProperties;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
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
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Feed logs of a company that feeds from the warehouse, on real PostgreSQL with the warehouse mocked: draws, edits,
 * deletes, failures halfway and the recovery that finishes them.
 */
@PostgresTest
@Import({FeedService.class, WarehouseFeedingService.class, FeedDrawRecovery.class, FeedAccessService.class,
        CompanyFeedStatusService.class, WarehouseFeedingServiceTest.Config.class})
@TestPropertySource(properties = "warehouse.url=http://warehouse.test")
class WarehouseFeedingServiceTest {

    /** A sub-account: it draws as itself, under its parent farm's company. */
    private static final String ACCOUNT = "branch-1";
    private static final String COMPANY = "farm-1";
    private static final String BATCH = "batch-1";
    private static final String FEED = "Grower 3mm";
    private static final LocalDate DAY = LocalDate.of(2026, 12, 18);
    private static final JsonMapper JSON = JsonMapper.builder().build();

    @TestConfiguration
    @EnableConfigurationProperties(WarehouseProperties.class)
    static class Config {
    }

    @Autowired private FeedService feedService;
    @Autowired private FeedDrawRecovery recovery;
    @Autowired private WarehouseProperties properties;
    @Autowired private FeedLogRepository feedLogs;
    @Autowired private FeedLogIssueRepository logIssues;
    @Autowired private FeedDrawRepository draws;
    @Autowired private FeedReturnRepository returns;
    @Autowired private FeedAccessLinkRepository accessLinks;
    @Autowired private FeedStockRepository feedStocks;
    @Autowired private JdbcTemplate jdbcTemplate;
    @Autowired private PlatformTransactionManager transactionManager;
    @Autowired private FeedAccessService feedAccess;
    @Autowired private CompanyFeedStatusService companyStatus;
    @Autowired private jakarta.persistence.EntityManager entityManager;
    @Autowired private jakarta.persistence.EntityManagerFactory entityManagerFactory;
    @MockitoBean private WarehouseClient warehouse;

    private final AtomicInteger issueIds = new AtomicInteger();

    @BeforeEach
    void setUp() {
        jdbcTemplate.execute("TRUNCATE feed_draws, feed_returns, feed_log_issues, feed_logs, feed_stock, "
                + "feed_access_links, feed_company_statuses CASCADE");
        jdbcTemplate.execute("DROP TRIGGER IF EXISTS refuse_feed_logs ON feed_logs");
        jdbcTemplate.execute("DROP TRIGGER IF EXISTS slow_feed_returns ON feed_returns");
        properties.setUrl("http://warehouse.test");
        access(ACCOUNT, COMPANY, "acc-1", "tok-1", Instant.now().minusSeconds(60));
        // The parent farm's own access to a batch of the same id must never be used by the branch
        access(COMPANY, COMPANY, "acc-parent", "tok-parent", Instant.now());
        signIn(ACCOUNT, COMPANY);
        when(warehouse.me()).thenReturn(CompanyFeedStatusService.ACTIVE);
        when(warehouse.draw(anyString(), anyString(), anyString())).thenAnswer(call -> issued(call.getArgument(2)));
        when(warehouse.returnFeed(anyString(), anyString(), any())).thenAnswer(call ->
                new WarehouseApi.ReturnResult(call.getArgument(1), call.getArgument(2), BigDecimal.ZERO));
        when(warehouse.systemReturn(anyString(), anyString(), anyString(), any())).thenAnswer(call ->
                new WarehouseApi.ReturnResult(call.getArgument(2), call.getArgument(3), BigDecimal.ZERO));
        when(warehouse.systemCancelDraw(anyString(), anyString())).thenReturn(new WarehouseApi.DrawResult(List.of()));
        when(warehouse.availability()).thenReturn(List.of(new WarehouseApi.Availability(FEED,
                new BigDecimal("460.000"))));
    }

    @AfterEach
    void tearDown() {
        jdbcTemplate.execute("DROP TRIGGER IF EXISTS refuse_feed_logs ON feed_logs");
        jdbcTemplate.execute("DROP TRIGGER IF EXISTS slow_feed_returns ON feed_returns");
        TenantContext.clear();
    }

    // ---- Drawing ----

    @Test
    void aFeedingIsDrawnAsTheSubAccountAndSavedWithItsIssue() {
        FeedLog saved = feedService.createFeedLog(feeding(40), "k-1");

        ArgumentCaptor<String> body = ArgumentCaptor.forClass(String.class);
        verify(warehouse).draw(anyString(), eq("tok-1"), body.capture());
        WarehouseApi.DrawRequest sent = JSON.readValue(body.getValue(), WarehouseApi.DrawRequest.class);
        assertThat(sent.accessId()).isEqualTo("acc-1");
        assertThat(sent.feedType()).isEqualTo(FEED);
        assertThat(sent.lines()).singleElement().satisfies(line -> {
            assertThat(line.feedingDate()).isEqualTo(DAY);
            assertThat(line.kg()).isEqualByComparingTo("40");
        });
        assertThat(sent.replacesIssueIds()).isEmpty();

        assertThat(saved.getTenantId()).isEqualTo(ACCOUNT);
        assertThat(saved.getAmount()).isEqualTo(40.0);
        assertThat(links(saved.getId())).containsExactly("i-1=40");
        FeedDraw draw = onlyDraw();
        assertThat(draw.getState()).isEqualTo(FeedDraw.DrawState.DONE);
        assertThat(draw.getTenantId()).isEqualTo(ACCOUNT);
        assertThat(draw.getCompanyId()).isEqualTo(COMPANY);
        assertThat(draw.getIdemKey()).isEqualTo("k-1");
        // api's own key, so that one account's key can never touch another account's draw
        assertThat(draw.getWarehouseKey()).isNotEqualTo("k-1");
        verify(warehouse, never()).returnFeed(anyString(), anyString(), any());
    }

    @Test
    void aBulkEntryIsOneDrawWithOneIssuePerLogInLineOrder() {
        BulkFeedLogResponse response = feedService.createFeedLogsBulk(new BulkFeedLogRequest(BATCH, FEED, List.of(
                new BulkFeedLogRequest.Entry(DAY, "07:00", 20.0),
                new BulkFeedLogRequest.Entry(DAY.minusDays(1), "17:00", 15.5))), "k-1");

        verify(warehouse, times(1)).draw(anyString(), anyString(), anyString());
        assertThat(response.createdIds()).hasSize(2);
        assertThat(response.totalKg()).isEqualTo(35.5);
        assertThat(response.remainingStockKg()).isEqualTo(460.0);
        FeedLog first = feedLogs.findById(response.createdIds().get(0)).orElseThrow();
        FeedLog second = feedLogs.findById(response.createdIds().get(1)).orElseThrow();
        assertThat(first.getAmount()).isEqualTo(20.0);
        assertThat(first.getTime()).isEqualTo("07:00");
        assertThat(links(first.getId())).containsExactly("i-1=20");
        assertThat(second.getDate()).isEqualTo(DAY.minusDays(1));
        assertThat(links(second.getId())).containsExactly("i-2=15.5");
    }

    @Test
    void aWarehouseRefusalSavesNoLog() {
        doThrow(new WarehouseRefusalException(400, "This would take more than the daily maximum"))
                .when(warehouse).draw(anyString(), anyString(), anyString());

        assertThatThrownBy(() -> feedService.createFeedLog(feeding(80), "k-1"))
                .hasMessage("This would take more than the daily maximum");

        assertThat(feedLogs.findAll()).isEmpty();
        assertThat(onlyDraw().getState()).isEqualTo(FeedDraw.DrawState.UNDONE);
        // Sent once and refused: nothing was drawn, so nothing needs cancelling
        verify(warehouse, never()).systemCancelDraw(anyString(), anyString());
        // A retry of the same click is told what happened, and draws nothing
        assertThatThrownBy(() -> feedService.createFeedLog(feeding(80), "k-1"))
                .hasMessage("This would take more than the daily maximum");
        verify(warehouse, times(1)).draw(anyString(), anyString(), anyString());
    }

    @Test
    void warehouseDownSavesNoLogAndSaysSoAndRecoveryUndoesWhatItMayHaveIssued() {
        doThrow(new WarehouseUnavailableException())
                .when(warehouse).draw(anyString(), anyString(), anyString());

        assertThatThrownBy(() -> feedService.createFeedLog(feeding(40), "k-1"))
                .isInstanceOf(WarehouseUnavailableException.class)
                .hasMessage(WarehouseUnavailableException.MESSAGE);
        assertThat(feedLogs.findAll()).isEmpty();
        FeedDraw draw = onlyDraw();
        assertThat(draw.getState()).isEqualTo(FeedDraw.DrawState.PENDING);

        // Not yet: the browser may still retry it
        assertThat(recoverAsJob().undone()).isZero();
        age(draw, 6);
        assertThat(recoverAsJob().undone()).isEqualTo(1);

        verify(warehouse).systemCancelDraw(COMPANY, draw.getWarehouseKey());
        assertThat(onlyDraw().getState()).isEqualTo(FeedDraw.DrawState.UNDONE);
        assertThatThrownBy(() -> feedService.createFeedLog(feeding(40), "k-1"))
                .hasMessage(WarehouseFeedingService.NOT_SAVED);
        assertThat(feedLogs.findAll()).isEmpty();
    }

    @Test
    void aFailedLogSaveIsUndoneByRecovery() {
        refuseFeedLogInserts();

        assertThatThrownBy(() -> feedService.createFeedLog(feeding(40), "k-1"))
                .hasMessage(WarehouseFeedingService.SAVE_FAILED)
                .matches(WarehouseFeedingServiceTest::retryable);

        jdbcTemplate.execute("DROP TRIGGER refuse_feed_logs ON feed_logs");
        assertThat(feedLogs.findAll()).isEmpty();
        assertThat(logIssues.findAll()).isEmpty();
        FeedDraw draw = onlyDraw();
        assertThat(draw.getState()).isEqualTo(FeedDraw.DrawState.PENDING);
        age(draw, 6);

        recoverAsJob();

        verify(warehouse).systemCancelDraw(COMPANY, draw.getWarehouseKey());
        assertThat(onlyDraw().getState()).isEqualTo(FeedDraw.DrawState.UNDONE);
        assertThat(feedLogs.findAll()).isEmpty();
    }

    @Test
    void aRepeatedKeyDrawsOnce() {
        FeedLog first = feedService.createFeedLog(feeding(40), "k-1");
        FeedLog again = feedService.createFeedLog(feeding(40), "k-1");

        assertThat(again.getId()).isEqualTo(first.getId());
        verify(warehouse, times(1)).draw(anyString(), anyString(), anyString());
        assertThat(feedLogs.findAll()).hasSize(1);
    }

    @Test
    void aKeyUsedForAnotherFeedingIsRefused() {
        feedService.createFeedLog(feeding(40), "k-1");

        assertThatThrownBy(() -> feedService.createFeedLog(feeding(30), "k-1"))
                .hasMessage(WarehouseFeedingService.KEY_REUSED);
        assertThat(feedLogs.findAll()).hasSize(1);
    }

    @Test
    void withoutAKeyEveryCallIsItsOwnFeeding() {
        feedService.createFeedLog(feeding(40));
        feedService.createFeedLog(feeding(40));

        assertThat(feedLogs.findAll()).hasSize(2);
        assertThat(draws.findAll()).extracting(FeedDraw::getIdemKey).doesNotHaveDuplicates();
    }

    @Test
    void aLostAnswerIsSentAgainWithTheSameKeyAndBytesAndSavedOnce() {
        List<String> keys = new ArrayList<>();
        List<String> bodies = new ArrayList<>();
        doAnswer(call -> {
            keys.add(call.getArgument(0));
            bodies.add(call.getArgument(2));
            if (keys.size() == 1) {
                // Issued, but the answer never arrived
                throw new WarehouseUnavailableException();
            }
            return issued(call.getArgument(2));
        }).when(warehouse).draw(anyString(), anyString(), anyString());

        assertThatThrownBy(() -> feedService.createFeedLog(feeding(40), "k-1"))
                .isInstanceOf(WarehouseUnavailableException.class);
        FeedLog saved = feedService.createFeedLog(feeding(40), "k-1");

        assertThat(keys).hasSize(2).containsOnly(keys.get(0));
        assertThat(bodies).hasSize(2).containsOnly(bodies.get(0));
        assertThat(feedLogs.findAll()).extracting(FeedLog::getId).containsExactly(saved.getId());
        assertThat(onlyDraw().getSends()).isEqualTo(2);
    }

    @Test
    void aRetryAfterRecoveryMayHaveTakenItDrawsNothing() {
        doThrow(new WarehouseUnavailableException())
                .when(warehouse).draw(anyString(), anyString(), anyString());
        assertThatThrownBy(() -> feedService.createFeedLog(feeding(40), "k-1"));
        age(onlyDraw(), 6);

        assertThatThrownBy(() -> feedService.createFeedLog(feeding(40), "k-1"))
                .hasMessage(WarehouseFeedingService.BEING_UNDONE)
                .matches(WarehouseFeedingServiceTest::isFinal);
        verify(warehouse, times(1)).draw(anyString(), anyString(), anyString());
    }

    @Test
    void aRefusalOfAResendCancelsTheKeyInCaseTheFirstSendIssued() {
        AtomicInteger sends = new AtomicInteger();
        doAnswer(call -> {
            if (sends.incrementAndGet() == 1) {
                throw new WarehouseUnavailableException();
            }
            throw new WarehouseRefusalException(400, "Not enough Grower 3mm available to you");
        }).when(warehouse).draw(anyString(), anyString(), anyString());
        assertThatThrownBy(() -> feedService.createFeedLog(feeding(40), "k-1"));

        assertThatThrownBy(() -> feedService.createFeedLog(feeding(40), "k-1"))
                .hasMessage("Not enough Grower 3mm available to you");

        verify(warehouse).systemCancelDraw(COMPANY, onlyDraw().getWarehouseKey());
        assertThat(onlyDraw().getState()).isEqualTo(FeedDraw.DrawState.UNDONE);
        assertThat(feedLogs.findAll()).isEmpty();
    }

    @Test
    void twoRequestsWithOneKeyAtOnceSaveOneFeeding() throws Exception {
        CountDownLatch bothSent = new CountDownLatch(2);
        doAnswer(call -> {
            bothSent.countDown();
            bothSent.await(2, TimeUnit.SECONDS);
            // The warehouse answers a repeat of its key with the first result
            return new WarehouseApi.DrawResult(List.of(new WarehouseApi.DrawResult.Issued("i-1", DAY,
                    new BigDecimal("40.000"), BigDecimal.ONE)));
        }).when(warehouse).draw(anyString(), anyString(), anyString());

        List<String> ids = runTogether(2, () -> feedService.createFeedLog(feeding(40), "k-1").getId());

        assertThat(ids).hasSize(2).containsOnly(ids.get(0));
        assertThat(feedLogs.findAll()).hasSize(1);
        assertThat(logIssues.findAll()).hasSize(1);
        assertThat(onlyDraw().getState()).isEqualTo(FeedDraw.DrawState.DONE);
    }

    @Test
    void aDrawAnsweredWhileRecoveryCancelsItSavesNothing() throws Exception {
        CountDownLatch sent = new CountDownLatch(1);
        CountDownLatch cancelled = new CountDownLatch(1);
        doAnswer(call -> {
            sent.countDown();
            cancelled.await(5, TimeUnit.SECONDS);
            return issued(call.getArgument(2));
        }).when(warehouse).draw(anyString(), anyString(), anyString());
        ExecutorService pool = Executors.newSingleThreadExecutor();
        try {
            Future<?> feeding = pool.submit(() -> {
                signIn(ACCOUNT, COMPANY);
                try {
                    return feedService.createFeedLog(feeding(40), "k-1");
                } finally {
                    TenantContext.clear();
                }
            });
            assertThat(sent.await(5, TimeUnit.SECONDS)).isTrue();
            age(onlyDraw(), 6);
            // Recovery decides to cancel, but the warehouse does not answer it yet
            when(warehouse.systemCancelDraw(anyString(), anyString())).thenThrow(new WarehouseUnavailableException());
            assertThat(recoverAsJob().undone()).isZero();
            cancelled.countDown();

            assertThatThrownBy(() -> feeding.get(10, TimeUnit.SECONDS))
                    .hasRootCauseMessage(WarehouseFeedingService.BEING_UNDONE);
        } finally {
            pool.shutdownNow();
        }
        assertThat(feedLogs.findAll()).isEmpty();
        assertThat(onlyDraw().getState()).isEqualTo(FeedDraw.DrawState.PENDING);

        org.mockito.Mockito.reset(warehouse);
        when(warehouse.systemCancelDraw(anyString(), anyString())).thenReturn(new WarehouseApi.DrawResult(List.of()));
        assertThat(recoverAsJob().undone()).isEqualTo(1);
        assertThat(onlyDraw().getState()).isEqualTo(FeedDraw.DrawState.UNDONE);
        assertThat(feedLogs.findAll()).isEmpty();
    }

    @Test
    void aCancelTheWarehouseRefusesStaysPendingFlaggedAndIsTriedAgain() {
        doThrow(new WarehouseUnavailableException())
                .when(warehouse).draw(anyString(), anyString(), anyString());
        when(warehouse.systemCancelDraw(anyString(), anyString())).thenThrow(new WarehouseRefusalException(400,
                "Issue i-1 of this draw has since been replaced by another draw; cancel that draw first"));
        assertThatThrownBy(() -> feedService.createFeedLog(feeding(40), "k-1"));
        age(onlyDraw(), 6);

        assertThat(recoverAsJob().undone()).isZero();
        assertThat(recoverAsJob().undone()).isZero();

        FeedDraw draw = onlyDraw();
        assertThat(draw.getState()).isEqualTo(FeedDraw.DrawState.PENDING);
        assertThat(draw.getRecoveryError()).contains("since been replaced");
        assertThat(draw.getRecoveryAttempts()).isEqualTo(2);
        verify(warehouse, times(2)).systemCancelDraw(COMPANY, draw.getWarehouseKey());
    }

    @Test
    void nothingOlderThanTheWarehouseKeepsKeysIsSentAgain() {
        doThrow(new WarehouseUnavailableException())
                .when(warehouse).draw(anyString(), anyString(), anyString());
        assertThatThrownBy(() -> feedService.createFeedLog(feeding(40), "k-1"));
        jdbcTemplate.update("UPDATE feed_draws SET created_at = now() - interval '91 days'");

        recoverAsJob();

        verify(warehouse, never()).systemCancelDraw(anyString(), anyString());
        assertThat(onlyDraw().getState()).isEqualTo(FeedDraw.DrawState.PENDING);
        assertThat(onlyDraw().getRecoveryError()).contains("not sent again");
        assertThatThrownBy(() -> feedService.createFeedLog(feeding(40), "k-1"))
                .hasMessageContaining("warehouse operator");
        verify(warehouse, times(1)).draw(anyString(), anyString(), anyString());
    }

    @Test
    void anIssueThatDoesNotMatchItsLineIsNotSaved() {
        doAnswer(call -> new WarehouseApi.DrawResult(List.of(new WarehouseApi.DrawResult.Issued("i-1", DAY,
                new BigDecimal("4.000"), BigDecimal.ONE)))).when(warehouse).draw(anyString(), anyString(), anyString());

        assertThatThrownBy(() -> feedService.createFeedLog(feeding(40), "k-1"))
                .hasMessage(WarehouseFeedingService.SAVE_FAILED)
                .matches(WarehouseFeedingServiceTest::retryable);

        assertThat(feedLogs.findAll()).isEmpty();
        assertThat(onlyDraw().getState()).isEqualTo(FeedDraw.DrawState.PENDING);
    }

    @Test
    void whatIsLeftIsAbsentWhenTheWarehouseCannotSay() {
        when(warehouse.availability()).thenThrow(new WarehouseUnavailableException());

        BulkFeedLogResponse response = feedService.createFeedLogsBulk(new BulkFeedLogRequest(BATCH, FEED,
                List.of(new BulkFeedLogRequest.Entry(DAY, "07:00", 20.0))), "k-1");

        assertThat(response.createdIds()).hasSize(1);
        assertThat(response.remainingStockKg()).isNull();
    }

    // ---- Editing ----

    @Test
    void editingFortyToThirtyKgReturnsTen() {
        FeedLog log = feedService.createFeedLog(feeding(40), "k-1");

        FeedLog edited = feedService.updateFeedLog(log.getId(), edit(log, DAY, FEED, 30.0), "k-2");

        verify(warehouse).returnFeed(anyString(), eq("i-1"), argThatKg("10"));
        verify(warehouse, times(1)).draw(anyString(), anyString(), anyString());
        assertThat(edited.getAmount()).isEqualTo(30.0);
        assertThat(links(log.getId())).containsExactly("i-1=30");
        assertThat(returns.findAll()).singleElement()
                .satisfies(give -> assertThat(give.getState()).isEqualTo(FeedReturn.ReturnState.DONE));
    }

    @Test
    void changingTheDateDrawsAnewReplacingTheIssue() {
        FeedLog log = feedService.createFeedLog(feeding(40), "k-1");

        FeedLog edited = feedService.updateFeedLog(log.getId(), edit(log, DAY.minusDays(1), FEED, 40.0), "k-2");

        ArgumentCaptor<String> body = ArgumentCaptor.forClass(String.class);
        verify(warehouse, times(2)).draw(anyString(), anyString(), body.capture());
        WarehouseApi.DrawRequest sent = JSON.readValue(body.getAllValues().get(1), WarehouseApi.DrawRequest.class);
        assertThat(sent.replacesIssueIds()).containsExactly("i-1");
        assertThat(sent.lines()).singleElement()
                .satisfies(line -> assertThat(line.feedingDate()).isEqualTo(DAY.minusDays(1)));
        assertThat(edited.getDate()).isEqualTo(DAY.minusDays(1));
        assertThat(links(log.getId())).containsExactly("i-2=40");
        verify(warehouse, never()).returnFeed(anyString(), anyString(), any());
    }

    @Test
    void moreFeedOrAnotherFeedTypeDrawsAnewReplacingTheIssue() {
        FeedLog log = feedService.createFeedLog(feeding(40), "k-1");

        feedService.updateFeedLog(log.getId(), edit(log, DAY, FEED, 50.0), "k-2");
        feedService.updateFeedLog(log.getId(), edit(log, DAY, "Starter 1mm", 50.0), "k-3");

        ArgumentCaptor<String> body = ArgumentCaptor.forClass(String.class);
        verify(warehouse, times(3)).draw(anyString(), anyString(), body.capture());
        assertThat(JSON.readValue(body.getAllValues().get(1), WarehouseApi.DrawRequest.class).replacesIssueIds())
                .containsExactly("i-1");
        WarehouseApi.DrawRequest third = JSON.readValue(body.getAllValues().get(2), WarehouseApi.DrawRequest.class);
        assertThat(third.replacesIssueIds()).containsExactly("i-2");
        assertThat(third.feedType()).isEqualTo("Starter 1mm");
        assertThat(links(log.getId())).containsExactly("i-3=50");
        assertThat(feedLogs.findById(log.getId()).orElseThrow().getFeedType()).isEqualTo("Starter 1mm");
    }

    @Test
    void aRefusedEditLeavesTheLogAndItsIssueAsTheyWere() {
        FeedLog log = feedService.createFeedLog(feeding(40), "k-1");
        doThrow(new WarehouseRefusalException(400, "This would take more than the daily maximum"))
                .when(warehouse).draw(anyString(), anyString(), anyString());

        assertThatThrownBy(() -> feedService.updateFeedLog(log.getId(), edit(log, DAY, FEED, 90.0), "k-2"))
                .hasMessage("This would take more than the daily maximum");

        assertThat(feedLogs.findById(log.getId()).orElseThrow().getAmount()).isEqualTo(40.0);
        assertThat(links(log.getId())).containsExactly("i-1=40");
    }

    @Test
    void anIssueOfAnOlderAccessIsGivenBackAndTheFeedDrawnAnew() {
        FeedLog log = feedService.createFeedLog(feeding(40), "k-1");
        access(ACCOUNT, COMPANY, "acc-2", "tok-2", Instant.now().plusSeconds(60));

        feedService.updateFeedLog(log.getId(), edit(log, DAY, FEED, 50.0), "k-2");

        ArgumentCaptor<String> body = ArgumentCaptor.forClass(String.class);
        verify(warehouse).draw(anyString(), eq("tok-2"), body.capture());
        WarehouseApi.DrawRequest sent = JSON.readValue(body.getValue(), WarehouseApi.DrawRequest.class);
        assertThat(sent.accessId()).isEqualTo("acc-2");
        assertThat(sent.replacesIssueIds()).isEmpty();
        verify(warehouse).returnFeed(anyString(), eq("i-1"), argThatKg("40"));
        assertThat(links(log.getId())).containsExactly("i-2=50");
    }

    @Test
    void onlyTheTimeChangedMovesNoFeed() {
        FeedLog log = feedService.createFeedLog(feeding(40), "k-1");
        FeedLog change = edit(log, DAY, FEED, 40.0);
        change.setTime("18:30");

        FeedLog edited = feedService.updateFeedLog(log.getId(), change, "k-2");

        assertThat(edited.getTime()).isEqualTo("18:30");
        verify(warehouse, times(1)).draw(anyString(), anyString(), anyString());
        verify(warehouse, never()).returnFeed(anyString(), anyString(), any());
    }

    // ---- Deleting ----

    @Test
    void deletingGivesBackEveryIssue() {
        FeedLog log = feedService.createFeedLog(feeding(40), "k-1");
        jdbcTemplate.update("INSERT INTO feed_log_issues (id, tenant_id, feed_log_id, issue_id, access_id, kg, "
                + "created_at) VALUES ('extra', ?, ?, 'i-old', 'acc-0', 12.5, now() - interval '1 day')",
                ACCOUNT, log.getId());

        feedService.deleteFeedLog(log.getId(), "k-2");

        verify(warehouse).returnFeed(anyString(), eq("i-1"), argThatKg("40"));
        verify(warehouse).returnFeed(anyString(), eq("i-old"), argThatKg("12.5"));
        assertThat(feedLogs.findAll()).isEmpty();
        assertThat(logIssues.findAll()).isEmpty();
    }

    @Test
    void aRefusedReturnLeavesTheLogUnchanged() {
        FeedLog log = feedService.createFeedLog(feeding(40), "k-1");
        when(warehouse.returnFeed(anyString(), anyString(), any()))
                .thenThrow(new WarehouseRefusalException(400, "Only 0 kg of this issue can be returned"));

        assertThatThrownBy(() -> feedService.deleteFeedLog(log.getId(), "k-2"))
                .hasMessage("Only 0 kg of this issue can be returned");
        assertThatThrownBy(() -> feedService.updateFeedLog(log.getId(), edit(log, DAY, FEED, 30.0), "k-3"))
                .hasMessage("Only 0 kg of this issue can be returned");

        FeedLog kept = feedLogs.findById(log.getId()).orElseThrow();
        assertThat(kept.getAmount()).isEqualTo(40.0);
        assertThat(links(log.getId())).containsExactly("i-1=40");
        assertThat(returns.findAll()).extracting(FeedReturn::getState)
                .containsOnly(FeedReturn.ReturnState.REFUSED);
    }

    @Test
    void aReturnWithNoAnswerIsFinishedByRecoveryWithTheSameKeyAndKg() {
        FeedLog log = feedService.createFeedLog(feeding(40), "k-1");
        when(warehouse.returnFeed(anyString(), anyString(), any())).thenThrow(new WarehouseUnavailableException());

        assertThatThrownBy(() -> feedService.deleteFeedLog(log.getId(), "k-2"))
                .hasMessage(WarehouseFeedingService.RETURN_PENDING)
                .matches(WarehouseFeedingServiceTest::retryable);
        assertThat(feedLogs.findById(log.getId())).isPresent();
        // Another change of the log waits until this one is finished
        assertThatThrownBy(() -> feedService.updateFeedLog(log.getId(), edit(log, DAY, FEED, 30.0), "k-3"))
                .hasMessage(WarehouseFeedingService.CHANGING)
                .matches(WarehouseFeedingServiceTest::retryable);

        FeedReturn pending = returns.findAll().get(0);
        jdbcTemplate.update("UPDATE feed_returns SET created_at = now() - interval '6 minutes'");
        assertThat(recoverAsJob().returned()).isEqualTo(1);

        ArgumentCaptor<String> key = ArgumentCaptor.forClass(String.class);
        verify(warehouse).returnFeed(key.capture(), eq("i-1"), argThatKg("40"));
        verify(warehouse).systemReturn(eq(key.getValue()), eq(COMPANY), eq("i-1"), argThatKg("40"));
        assertThat(pending.getReturnKey()).isEqualTo(key.getValue());
        assertThat(feedLogs.findAll()).isEmpty();
        assertThat(logIssues.findAll()).isEmpty();
    }

    @Test
    void aRetriedDeleteFinishesWithTheSameKey() {
        FeedLog log = feedService.createFeedLog(feeding(40), "k-1");
        AtomicInteger calls = new AtomicInteger();
        when(warehouse.returnFeed(anyString(), anyString(), any())).thenAnswer(call -> {
            if (calls.getAndIncrement() == 0) {
                throw new WarehouseUnavailableException();
            }
            return new WarehouseApi.ReturnResult("i-1", call.getArgument(2), BigDecimal.ZERO);
        });
        assertThatThrownBy(() -> feedService.deleteFeedLog(log.getId(), "k-2"));

        feedService.deleteFeedLog(log.getId(), "k-2");

        ArgumentCaptor<String> keys = ArgumentCaptor.forClass(String.class);
        verify(warehouse, times(2)).returnFeed(keys.capture(), eq("i-1"), argThatKg("40"));
        assertThat(keys.getAllValues()).containsOnly(keys.getAllValues().get(0));
        assertThat(feedLogs.findAll()).isEmpty();
    }

    @Test
    void twoDeletesWithOneKeyAtOnceGiveTheFeedBackOnce() throws Exception {
        FeedLog log = feedService.createFeedLog(feeding(40), "k-1");
        CountDownLatch bothIn = new CountDownLatch(2);
        when(warehouse.returnFeed(anyString(), anyString(), any())).thenAnswer(call -> {
            bothIn.countDown();
            bothIn.await(1, TimeUnit.SECONDS);
            return new WarehouseApi.ReturnResult("i-1", call.getArgument(2), BigDecimal.ZERO);
        });

        runTogether(2, () -> {
            feedService.deleteFeedLog(log.getId(), "k-2");
            return true;
        });

        ArgumentCaptor<String> keys = ArgumentCaptor.forClass(String.class);
        verify(warehouse, org.mockito.Mockito.atLeastOnce()).returnFeed(keys.capture(), eq("i-1"), argThatKg("40"));
        assertThat(keys.getAllValues()).containsOnly(keys.getAllValues().get(0));
        assertThat(returns.findAll()).hasSize(1);
        assertThat(feedLogs.findAll()).isEmpty();
    }

    @Test
    void twoDifferentEditsAtOnceChangeTheLogOnce() throws Exception {
        FeedLog log = feedService.createFeedLog(feeding(40), "k-1");
        CountDownLatch bothIn = new CountDownLatch(2);
        when(warehouse.returnFeed(anyString(), anyString(), any())).thenAnswer(call -> {
            bothIn.countDown();
            bothIn.await(1, TimeUnit.SECONDS);
            return new WarehouseApi.ReturnResult("i-1", call.getArgument(2), BigDecimal.ZERO);
        });
        AtomicInteger next = new AtomicInteger();

        List<String> outcomes = runTogether(2, () -> {
            int mine = next.incrementAndGet();
            try {
                feedService.updateFeedLog(log.getId(), edit(log, DAY, FEED, mine == 1 ? 30.0 : 20.0), "k-" + mine
                        + "-edit");
                return "saved";
            } catch (BusinessException refused) {
                return refused.getMessage();
            }
        });

        assertThat(outcomes).containsOnlyOnce("saved");
        verify(warehouse, times(1)).returnFeed(anyString(), eq("i-1"), any());
        double amount = feedLogs.findById(log.getId()).orElseThrow().getAmount();
        assertThat(links(log.getId())).containsExactly("i-1=" + (int) amount);
    }

    @Test
    void oldLogsWithoutAnIssueAreChangedHereAndMoveNoStock() {
        String stockId = feedStocks.save(FeedStock.builder().feedType(FEED).currentStock(100.0).threshold(1.0)
                .tenantId(COMPANY).build()).getId();
        String id = feedLogs.save(FeedLog.builder().batchId(BATCH).date(DAY).feedType(FEED).amount(40.0)
                .tenantId(ACCOUNT).build()).getId();
        FeedLog old = feedLogs.findById(id).orElseThrow();

        feedService.updateFeedLog(id, edit(old, DAY, FEED, 10.0), "k-1");
        assertThat(feedLogs.findById(id).orElseThrow().getAmount()).isEqualTo(10.0);
        feedService.deleteFeedLog(id, "k-2");

        assertThat(feedLogs.findAll()).isEmpty();
        assertThat(feedStocks.findById(stockId).orElseThrow().getCurrentStock()).isEqualTo(100.0);
        verify(warehouse, never()).draw(anyString(), anyString(), anyString());
        verify(warehouse, never()).returnFeed(anyString(), anyString(), any());
    }

    // ---- Refused returns: the log follows what the warehouse holds ----

    @Test
    void aRefusedReturnStopsTheUnsentOnesAndLowersTheLogByWhatWasGivenBack() {
        String id = logWithIssues("i-a", "10", "i-b", "12.5", "i-c", "40");
        doAnswer(call -> {
            if ("i-b".equals(call.getArgument(1))) {
                throw new WarehouseRefusalException(400, "Only 2 kg of this issue can be returned");
            }
            return new WarehouseApi.ReturnResult(call.getArgument(1), call.getArgument(2), BigDecimal.ZERO);
        }).when(warehouse).returnFeed(anyString(), anyString(), any());

        assertThatThrownBy(() -> feedService.deleteFeedLog(id, "k-1"))
                .hasMessageContaining("Only 2 kg of this issue can be returned")
                .hasMessageContaining("10 kg")
                .hasMessageContaining("52.5 kg");

        verify(warehouse, never()).returnFeed(anyString(), eq("i-c"), any());
        assertThat(feedLogs.findById(id).orElseThrow().getAmount()).isEqualTo(52.5);
        assertThat(links(id)).containsExactlyInAnyOrder("i-b=12.5", "i-c=40");
        // Recovery never sends a return of a refused change that was not sent
        jdbcTemplate.update("UPDATE feed_returns SET created_at = now() - interval '6 minutes'");
        recoverAsJob();
        verify(warehouse, never()).systemReturn(anyString(), anyString(), anyString(), any());
        // The next change of the log is not blocked
        assertThat(returns.findAll()).extracting(FeedReturn::getState)
                .doesNotContain(FeedReturn.ReturnState.PENDING);
    }

    @Test
    void aReturnSentBeforeTheRefusalIsStillFinishedAndLowersTheLog() {
        String id = logWithIssues("i-a", "10", "i-b", "12.5", "i-c", "40");
        doThrow(new WarehouseUnavailableException()).when(warehouse).returnFeed(anyString(), anyString(), any());
        assertThatThrownBy(() -> feedService.deleteFeedLog(id, "k-1"))
                .hasMessage(WarehouseFeedingService.RETURN_PENDING)
                .matches(WarehouseFeedingServiceTest::retryable);
        jdbcTemplate.update("UPDATE feed_returns SET created_at = now() - interval '6 minutes'");
        AtomicInteger aAnswered = new AtomicInteger();
        doAnswer(call -> {
            String issue = call.getArgument(2);
            if ("i-a".equals(issue) && aAnswered.get() == 0) {
                throw new WarehouseUnavailableException();
            }
            if ("i-b".equals(issue)) {
                throw new WarehouseRefusalException(400, "Only 2 kg of this issue can be returned");
            }
            return new WarehouseApi.ReturnResult(issue, call.getArgument(3), BigDecimal.ZERO);
        }).when(warehouse).systemReturn(anyString(), anyString(), anyString(), any());

        recoverAsJob();

        verify(warehouse, never()).systemReturn(anyString(), anyString(), eq("i-c"), any());
        assertThat(feedLogs.findById(id).orElseThrow().getAmount()).isEqualTo(62.5);

        aAnswered.set(1);
        recoverAsJob();

        verify(warehouse, never()).systemReturn(anyString(), anyString(), eq("i-c"), any());
        assertThat(feedLogs.findById(id).orElseThrow().getAmount()).isEqualTo(52.5);
        assertThat(links(id)).containsExactlyInAnyOrder("i-b=12.5", "i-c=40");
        assertThat(returns.findAll()).extracting(FeedReturn::getState)
                .doesNotContain(FeedReturn.ReturnState.PENDING);
    }

    @Test
    void aRefusedReturnOfAnOlderAccessStaysOnTheLogFlaggedAndGoesBackWithItsDelete() {
        FeedLog log = feedService.createFeedLog(feeding(40), "k-1");
        access(ACCOUNT, COMPANY, "acc-2", "tok-2", Instant.now().plusSeconds(60));
        doThrow(new WarehouseRefusalException(400, "The warehouse is counting stock"))
                .when(warehouse).returnFeed(anyString(), anyString(), any());

        FeedLog edited = feedService.updateFeedLog(log.getId(), edit(log, DAY, FEED, 50.0), "k-2");

        assertThat(edited.getAmount()).isEqualTo(50.0);
        assertThat(links(log.getId())).containsExactlyInAnyOrder("i-1=40", "i-2=50");
        FeedDraw change = draws.findByTenantIdAndIdemKey(ACCOUNT, "k-2").orElseThrow();
        assertThat(change.getState()).isEqualTo(FeedDraw.DrawState.DONE);
        assertThat(change.getRecoveryError()).contains("i-1").contains("The warehouse is counting stock");

        // A later edit of the amount counts only the log's own issue, and gives the old one back too
        doAnswer(call -> new WarehouseApi.ReturnResult(call.getArgument(1), call.getArgument(2), BigDecimal.ZERO))
                .when(warehouse).returnFeed(anyString(), anyString(), any());
        FeedLog lowered = feedService.updateFeedLog(log.getId(), edit(log, DAY, FEED, 45.0), "k-3");

        assertThat(lowered.getAmount()).isEqualTo(45.0);
        verify(warehouse).returnFeed(anyString(), eq("i-2"), argThatKg("5"));
        verify(warehouse, times(2)).returnFeed(anyString(), eq("i-1"), argThatKg("40"));
        assertThat(links(log.getId())).containsExactly("i-2=45");
    }

    @Test
    void aReturnRecoveryIsSendingWhenASiblingIsRefusedIsFinishedAndLowersTheLog() {
        String id = logWithIssues("i-a", "10", "i-b", "12.5", "i-c", "40");
        doThrow(new WarehouseUnavailableException()).when(warehouse).returnFeed(anyString(), anyString(), any());
        assertThatThrownBy(() -> feedService.deleteFeedLog(id, "k-1"))
                .hasMessage(WarehouseFeedingService.RETURN_PENDING)
                .matches(WarehouseFeedingServiceTest::retryable);
        jdbcTemplate.update("UPDATE feed_returns SET created_at = created_at - interval '6 minutes'");
        doThrow(new WarehouseRefusalException(400, "Only 2 kg of this issue can be returned"))
                .when(warehouse).returnFeed(anyString(), anyString(), any());
        AtomicReference<String> told = new AtomicReference<>();
        doAnswer(call -> {
            String issue = call.getArgument(2);
            if ("i-a".equals(issue)) {
                throw new WarehouseUnavailableException();
            }
            if ("i-b".equals(issue)) {
                // While recovery waits for the warehouse, the user's retry is refused for i-a
                told.set(runTogether(1, () -> {
                    try {
                        feedService.deleteFeedLog(id, "k-1");
                        return "deleted";
                    } catch (RuntimeException e) {
                        return e.getMessage();
                    }
                }).get(0));
            }
            return new WarehouseApi.ReturnResult(issue, call.getArgument(3), BigDecimal.ZERO);
        }).when(warehouse).systemReturn(anyString(), anyString(), anyString(), any());

        recoverAsJob();

        assertThat(told.get()).contains("Only 2 kg of this issue can be returned");
        verify(warehouse, never()).systemReturn(anyString(), anyString(), eq("i-c"), any());
        verify(warehouse, never()).returnFeed(anyString(), eq("i-c"), any());
        assertThat(feedLogs.findById(id).orElseThrow().getAmount()).isEqualTo(50.0);
        assertThat(links(id)).containsExactlyInAnyOrder("i-a=10", "i-c=40");
    }

    @Test
    void returnsRecoverySentWithNoAnswerAreFinishedAfterASiblingIsRefused() {
        String id = logWithIssues("i-a", "10", "i-b", "12.5", "i-c", "40");
        doThrow(new WarehouseUnavailableException()).when(warehouse).returnFeed(anyString(), anyString(), any());
        assertThatThrownBy(() -> feedService.deleteFeedLog(id, "k-1"))
                .hasMessage(WarehouseFeedingService.RETURN_PENDING)
                .matches(WarehouseFeedingServiceTest::retryable);
        jdbcTemplate.update("UPDATE feed_returns SET created_at = created_at - interval '6 minutes'");
        doThrow(new WarehouseUnavailableException())
                .when(warehouse).systemReturn(anyString(), anyString(), anyString(), any());
        recoverAsJob();
        doThrow(new WarehouseRefusalException(400, "Only 2 kg of this issue can be returned"))
                .when(warehouse).returnFeed(anyString(), anyString(), any());
        assertThatThrownBy(() -> feedService.deleteFeedLog(id, "k-1"))
                .hasMessageContaining("Only 2 kg of this issue can be returned");
        doAnswer(call -> new WarehouseApi.ReturnResult(call.getArgument(2), call.getArgument(3), BigDecimal.ZERO))
                .when(warehouse).systemReturn(anyString(), anyString(), anyString(), any());

        recoverAsJob();

        verify(warehouse, times(2)).systemReturn(anyString(), anyString(), eq("i-b"), any());
        verify(warehouse, times(2)).systemReturn(anyString(), anyString(), eq("i-c"), any());
        assertThat(feedLogs.findById(id).orElseThrow().getAmount()).isEqualTo(10.0);
        assertThat(links(id)).containsExactly("i-a=10");
    }

    @Test
    void feedTheWarehouseKeepsRefusingNeverBlocksEditsOrTheDeleteAndStaysRecorded() {
        FeedLog log = feedService.createFeedLog(feeding(40), "k-1");
        access(ACCOUNT, COMPANY, "acc-2", "tok-2", Instant.now().plusSeconds(60));
        doAnswer(call -> {
            if ("i-1".equals(call.getArgument(1))) {
                throw new WarehouseRefusalException(400, "The warehouse is counting stock");
            }
            return new WarehouseApi.ReturnResult(call.getArgument(1), call.getArgument(2), BigDecimal.ZERO);
        }).when(warehouse).returnFeed(anyString(), anyString(), any());
        feedService.updateFeedLog(log.getId(), edit(log, DAY, FEED, 50.0), "k-2");

        FeedLog lowered = feedService.updateFeedLog(log.getId(), edit(log, DAY, FEED, 45.0), "k-3");
        FeedLog sameKg = feedService.updateFeedLog(log.getId(), edit(log, DAY, FEED, 45.0), "k-4");
        feedService.deleteFeedLog(log.getId(), "k-5");

        assertThat(lowered.getAmount()).isEqualTo(45.0);
        assertThat(sameKg.getAmount()).isEqualTo(45.0);
        verify(warehouse).returnFeed(anyString(), eq("i-2"), argThatKg("5"));
        verify(warehouse).returnFeed(anyString(), eq("i-2"), argThatKg("45"));
        assertThat(feedLogs.findById(log.getId())).isEmpty();
        assertThat(draws.findByTenantIdAndIdemKey(ACCOUNT, "k-3").orElseThrow().getState())
                .isEqualTo(FeedDraw.DrawState.DONE);
        assertThat(draws.findByTenantIdAndIdemKey(ACCOUNT, "k-5").orElseThrow().getState())
                .isEqualTo(FeedDraw.DrawState.DONE);
        // What is owed outlives the log, for the operator to find
        assertThat(links(log.getId())).containsExactly("i-1=40");
        assertThat(draws.findAll()).filteredOn(draw -> draw.getRecoveryError() != null)
                .isNotEmpty()
                .allSatisfy(draw -> assertThat(draw.getRecoveryError()).contains("i-1")
                        .contains("The warehouse is counting stock"));
        assertThat(returns.findAll()).extracting(FeedReturn::getState)
                .doesNotContain(FeedReturn.ReturnState.PENDING);
    }

    @Test
    void twoEditsAtOnceGiveOwedFeedBackOnce() throws Exception {
        FeedLog log = logOwingFeed();
        doThrow(new WarehouseUnavailableException()).when(warehouse).returnFeed(anyString(), anyString(), any());
        // A return is committed a second after it is written, so the other edit gets in between
        jdbcTemplate.execute("CREATE OR REPLACE FUNCTION slow_feed_return() RETURNS trigger AS $$ BEGIN "
                + "PERFORM pg_sleep(1); RETURN NEW; END; $$ LANGUAGE plpgsql");
        jdbcTemplate.execute("CREATE TRIGGER slow_feed_returns BEFORE INSERT ON feed_returns "
                + "FOR EACH ROW EXECUTE FUNCTION slow_feed_return()");
        AtomicInteger keys = new AtomicInteger();

        runTogether(2, () -> {
            try {
                feedService.updateFeedLog(log.getId(), edit(log, DAY, FEED, 50.0), "edit-" + keys.incrementAndGet());
                return "edited";
            } catch (RuntimeException e) {
                return e.getMessage();
            }
        });

        jdbcTemplate.execute("DROP TRIGGER slow_feed_returns ON feed_returns");
        assertThat(returns.findAll()).filteredOn(give -> give.getIssueId().equals("i-1")
                        && give.getState() == FeedReturn.ReturnState.PENDING)
                .hasSize(1);
    }

    @Test
    void aRedrawBetweenASameKgEditAndItsGiveBackDoesNotGiveTheOwedFeedBackAgain() throws Exception {
        FeedLog log = logOwingFeed();
        doThrow(new WarehouseUnavailableException()).when(warehouse).returnFeed(anyString(), anyString(), any());
        CountDownLatch editSaved = new CountDownLatch(1);
        CountDownLatch giveBackMayStart = new CountDownLatch(1);
        // The same-kg edit stops after its local save commits, before it queues the owed feed
        PlatformTransactionManager pausing = new PausingTransactionManager(transactionManager, () -> "19:00".equals(
                jdbcTemplate.queryForObject("SELECT time FROM feed_logs WHERE id = ?", String.class, log.getId())),
                editSaved, giveBackMayStart);
        WarehouseFeedingService editing = new WarehouseFeedingService(feedLogs, logIssues, draws, returns, feedAccess,
                companyStatus, warehouse, properties, entityManager, entityManagerFactory, pausing,
                java.time.Duration.ofMinutes(5));
        CountDownLatch redrawSent = new CountDownLatch(1);
        CountDownLatch redrawAnswered = new CountDownLatch(1);
        doAnswer(call -> {
            redrawSent.countDown();
            redrawAnswered.await(10, TimeUnit.SECONDS);
            return issued(call.getArgument(2));
        }).when(warehouse).draw(anyString(), anyString(), anyString());
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            FeedLog timeOnly = edit(log, DAY, FEED, 50.0);
            timeOnly.setTime("19:00");
            Future<FeedLog> sameKg = pool.submit(() -> {
                signIn(ACCOUNT, COMPANY);
                try {
                    return editing.update(log.getId(), timeOnly, "k-same");
                } finally {
                    TenantContext.clear();
                }
            });
            assertThat(editSaved.await(10, TimeUnit.SECONDS)).isTrue();
            Future<FeedLog> redraw = pool.submit(() -> {
                signIn(ACCOUNT, COMPANY);
                try {
                    return feedService.updateFeedLog(log.getId(), edit(log, DAY, FEED, 60.0), "k-more");
                } finally {
                    TenantContext.clear();
                }
            });
            assertThat(redrawSent.await(10, TimeUnit.SECONDS)).isTrue();
            giveBackMayStart.countDown();
            sameKg.get(10, TimeUnit.SECONDS);
            redrawAnswered.countDown();

            assertThat(redraw.get(10, TimeUnit.SECONDS).getAmount()).isEqualTo(60.0);
        } finally {
            pool.shutdownNow();
        }
        assertThat(returns.findAll()).filteredOn(give -> give.getIssueId().equals("i-1")
                        && give.getState() == FeedReturn.ReturnState.PENDING)
                .hasSize(1);
        // The log shows the new issue; the owed one is still recorded, once, until the warehouse takes it
        assertThat(feedLogs.findById(log.getId()).orElseThrow().getAmount()).isEqualTo(60.0);
        assertThat(links(log.getId())).containsExactlyInAnyOrder("i-1=40", "i-3=60");
    }

    @Test
    void theDatabaseNeverHoldsTwoPendingReturnsOfOneIssue() {
        FeedLog log = logOwingFeed();
        String insert = "INSERT INTO feed_returns (id, tenant_id, company_id, draw_id, feed_log_id, issue_id, "
                + "return_key, kg, from_owed, state, recovery_attempts, created_at) "
                + "VALUES (?, ?, ?, 'd-1', ?, 'i-1', ?, 40, true, ?, 0, now())";
        jdbcTemplate.update(insert, UUID.randomUUID().toString(), ACCOUNT, COMPANY, log.getId(),
                UUID.randomUUID().toString(), "PENDING");
        jdbcTemplate.update(insert, UUID.randomUUID().toString(), ACCOUNT, COMPANY, log.getId(),
                UUID.randomUUID().toString(), "DONE");

        assertThatThrownBy(() -> jdbcTemplate.update(insert, UUID.randomUUID().toString(), ACCOUNT, COMPANY,
                log.getId(), UUID.randomUUID().toString(), "PENDING"))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
    }

    /** Waits once, before the first transaction a thread begins after {@code reached} holds. */
    private static final class PausingTransactionManager implements PlatformTransactionManager {
        private final PlatformTransactionManager delegate;
        private final java.util.function.BooleanSupplier reached;
        private final CountDownLatch paused;
        private final CountDownLatch resume;

        PausingTransactionManager(PlatformTransactionManager delegate, java.util.function.BooleanSupplier reached,
                                  CountDownLatch paused, CountDownLatch resume) {
            this.delegate = delegate;
            this.reached = reached;
            this.paused = paused;
            this.resume = resume;
        }

        @Override
        public org.springframework.transaction.TransactionStatus getTransaction(
                org.springframework.transaction.TransactionDefinition definition) {
            if (paused.getCount() > 0 && reached.getAsBoolean()) {
                paused.countDown();
                try {
                    resume.await(10, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
            return delegate.getTransaction(definition);
        }

        @Override
        public void commit(org.springframework.transaction.TransactionStatus status) {
            delegate.commit(status);
        }

        @Override
        public void rollback(org.springframework.transaction.TransactionStatus status) {
            delegate.rollback(status);
        }
    }

    @Test
    void aDeleteRecoveryFinishesStillGivesOwedFeedBack() {
        FeedLog log = logOwingFeed();
        doThrow(new WarehouseUnavailableException()).when(warehouse).returnFeed(anyString(), anyString(), any());
        assertThatThrownBy(() -> feedService.deleteFeedLog(log.getId(), "k-5"))
                .hasMessage(WarehouseFeedingService.RETURN_PENDING)
                .matches(WarehouseFeedingServiceTest::retryable);
        jdbcTemplate.update("UPDATE feed_returns SET created_at = created_at - interval '6 minutes' "
                + "WHERE state = 'PENDING'");
        doAnswer(call -> new WarehouseApi.ReturnResult(call.getArgument(2), call.getArgument(3), BigDecimal.ZERO))
                .when(warehouse).systemReturn(anyString(), anyString(), anyString(), any());

        recoverAsJob();

        assertThat(feedLogs.findById(log.getId())).isEmpty();
        verify(warehouse).systemReturn(anyString(), anyString(), eq("i-2"), argThatKg("50"));
        verify(warehouse).systemReturn(anyString(), anyString(), eq("i-1"), argThatKg("40"));
        assertThat(links(log.getId())).isEmpty();
    }

    /** A log of 50 kg in issue i-2 that still owes issue i-1 (40 kg) of an older access the warehouse refused. */
    private FeedLog logOwingFeed() {
        FeedLog log = feedService.createFeedLog(feeding(40), "k-1");
        access(ACCOUNT, COMPANY, "acc-2", "tok-2", Instant.now().plusSeconds(60));
        doThrow(new WarehouseRefusalException(400, "The warehouse is counting stock"))
                .when(warehouse).returnFeed(anyString(), anyString(), any());
        feedService.updateFeedLog(log.getId(), edit(log, DAY, FEED, 50.0), "k-2");
        assertThat(links(log.getId())).containsExactlyInAnyOrder("i-1=40", "i-2=50");
        return log;
    }

    // ---- A company that stops feeding from the warehouse ----

    @Test
    void aSuspendedCompanyGivesBackWhatItsLogsDrewAndNeverTouchesItsOwnStock() {
        String stockId = feedStocks.save(FeedStock.builder().feedType(FEED).currentStock(100.0).threshold(1.0)
                .tenantId(COMPANY).build()).getId();
        FeedLog drawn = feedService.createFeedLog(feeding(40), "k-1");
        FeedLog other = feedService.createFeedLog(feeding(30), "k-2");
        suspend();

        FeedLog lowered = feedService.updateFeedLog(drawn.getId(), edit(drawn, DAY, FEED, 25.0), "k-3");
        assertThatThrownBy(() -> feedService.updateFeedLog(drawn.getId(), edit(drawn, DAY, FEED, 60.0), "k-4"))
                .hasMessageContaining("does not feed from the warehouse");
        feedService.deleteFeedLog(other.getId(), "k-5");

        assertThat(lowered.getAmount()).isEqualTo(25.0);
        verify(warehouse).returnFeed(anyString(), eq("i-1"), argThatKg("15"));
        verify(warehouse).returnFeed(anyString(), eq("i-2"), argThatKg("30"));
        verify(warehouse, times(2)).draw(anyString(), anyString(), anyString());
        assertThat(feedLogs.findById(other.getId())).isEmpty();
        assertThat(feedStocks.findById(stockId).orElseThrow().getCurrentStock()).isEqualTo(100.0);
    }

    @Test
    void aSuspendedCompanysOwnLogsFollowItsOwnStockAgain() {
        String stockId = feedStocks.save(FeedStock.builder().feedType(FEED).currentStock(100.0).threshold(1.0)
                .tenantId(COMPANY).build()).getId();
        suspend();

        FeedLog saved = feedService.createFeedLog(feeding(40), "k-1");
        feedService.deleteFeedLog(saved.getId(), "k-2");
        FeedLog kept = feedService.createFeedLog(feeding(30), "k-3");

        assertThat(feedStocks.findById(stockId).orElseThrow().getCurrentStock()).isEqualTo(70.0);
        assertThat(kept.getTenantId()).isEqualTo(ACCOUNT);
        verify(warehouse, never()).returnFeed(anyString(), anyString(), any());
    }

    @Test
    void aChangeStuckPastTheKeyLifetimeSendsTheUserToTheOperator() {
        FeedLog log = feedService.createFeedLog(feeding(40), "k-1");
        doThrow(new WarehouseUnavailableException()).when(warehouse).returnFeed(anyString(), anyString(), any());
        assertThatThrownBy(() -> feedService.deleteFeedLog(log.getId(), "k-2"));
        jdbcTemplate.update("UPDATE feed_returns SET created_at = now() - interval '91 days'");
        jdbcTemplate.update("UPDATE feed_draws SET created_at = now() - interval '91 days' WHERE idem_key = 'k-2'");

        assertThatThrownBy(() -> feedService.updateFeedLog(log.getId(), edit(log, DAY, FEED, 30.0), "k-3"))
                .hasMessageContaining("warehouse operator");
        assertThatThrownBy(() -> feedService.deleteFeedLog(log.getId(), "k-2"))
                .hasMessageContaining("warehouse operator");
        verify(warehouse, times(1)).returnFeed(anyString(), anyString(), any());
    }

    private void suspend() {
        jdbcTemplate.execute("TRUNCATE feed_company_statuses");
        when(warehouse.me()).thenReturn(CompanyFeedStatusService.SUSPENDED);
    }

    /** A log drawn from the warehouse whose issues are given as id, kg pairs, oldest first. */
    private String logWithIssues(String... issuesAndKg) {
        BigDecimal total = BigDecimal.ZERO;
        for (int i = 1; i < issuesAndKg.length; i += 2) {
            total = total.add(new BigDecimal(issuesAndKg[i]));
        }
        String id = feedLogs.save(FeedLog.builder().batchId(BATCH).date(DAY).feedType(FEED)
                .amount(total.doubleValue()).tenantId(ACCOUNT).build()).getId();
        for (int i = 0; i < issuesAndKg.length; i += 2) {
            jdbcTemplate.update("INSERT INTO feed_log_issues (id, tenant_id, feed_log_id, issue_id, access_id, kg, "
                    + "created_at) VALUES (?, ?, ?, ?, 'acc-1', ?, now() - make_interval(mins => ?))",
                    UUID.randomUUID().toString(), ACCOUNT, id, issuesAndKg[i], new BigDecimal(issuesAndKg[i + 1]),
                    100 - i);
        }
        return id;
    }

    // ---- Tenancy and the company that is not switched on ----

    @Test
    void aCompanyThatIsNotSwitchedOnStillDeductsItsOwnStock() {
        when(warehouse.me()).thenReturn(CompanyFeedStatusService.ENROLLED);
        String stockId = feedStocks.save(FeedStock.builder().feedType(FEED).currentStock(100.0).threshold(1.0)
                .tenantId(COMPANY).build()).getId();

        FeedLog saved = feedService.createFeedLog(feeding(40), "k-1");
        feedService.updateFeedLog(saved.getId(), edit(saved, DAY, FEED, 30.0), "k-2");

        assertThat(feedStocks.findById(stockId).orElseThrow().getCurrentStock()).isEqualTo(70.0);
        assertThat(saved.getTenantId()).isEqualTo(ACCOUNT);
        assertThat(draws.findAll()).isEmpty();
        verify(warehouse, never()).draw(anyString(), anyString(), anyString());
        verify(warehouse, never()).returnFeed(anyString(), anyString(), any());
    }

    @Test
    void anotherFarmsLogCannotBeEditedOrDeleted() {
        TenantContext.clear();
        String theirs = feedLogs.save(FeedLog.builder().batchId("theirs").date(DAY).feedType(FEED).amount(40.0)
                .tenantId("farm-2").build()).getId();
        signIn(ACCOUNT, COMPANY);

        assertThatThrownBy(() -> feedService.updateFeedLog(theirs, feeding(10), "k-1"))
                .isInstanceOf(TenantIsolationException.class);
        assertThatThrownBy(() -> feedService.deleteFeedLog(theirs, "k-2"))
                .isInstanceOf(TenantIsolationException.class);

        assertThat(jdbcTemplate.queryForObject("SELECT amount FROM feed_logs WHERE id = ?", Double.class, theirs))
                .isEqualTo(40.0);
        assertThat(draws.findAll()).isEmpty();
    }

    @Test
    void recoverySeesEveryFarmAndNamesEachOnesCompany() {
        doThrow(new WarehouseUnavailableException())
                .when(warehouse).draw(anyString(), anyString(), anyString());
        assertThatThrownBy(() -> feedService.createFeedLog(feeding(40), "k-1"));
        access("farm-2", "farm-2", "acc-9", "tok-9", Instant.now());
        signIn("farm-2", null);
        assertThatThrownBy(() -> feedService.createFeedLog(feeding(40), "k-1"));
        jdbcTemplate.update("UPDATE feed_draws SET created_at = now() - interval '6 minutes'");
        signIn(ACCOUNT, COMPANY);

        assertThat(recovery.recover().undone()).isEqualTo(2);

        verify(warehouse).systemCancelDraw(eq(COMPANY), anyString());
        verify(warehouse).systemCancelDraw(eq("farm-2"), anyString());
        // The caller's context is given back as it was
        assertThat(TenantContext.getTenantId()).isEqualTo(ACCOUNT);
        assertThat(TenantContext.getParentTenantId()).isEqualTo(COMPANY);
    }

    @Test
    void theWarehouseIsNotCalledFromInsideATransaction() {
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        assertThatThrownBy(() -> tx.executeWithoutResult(status -> feedService.createFeedLog(feeding(40), "k-1")))
                .isInstanceOf(IllegalStateException.class);
        verify(warehouse, never()).draw(anyString(), anyString(), anyString());
    }

    // ---- Helpers ----

    private FeedDrawRecovery.Result recoverAsJob() {
        String tenant = TenantContext.getTenantId();
        String parent = TenantContext.getParentTenantId();
        TenantContext.clear();
        try {
            return recovery.recover();
        } finally {
            signIn(tenant, parent);
        }
    }

    private WarehouseApi.DrawResult issued(String body) {
        WarehouseApi.DrawRequest request = JSON.readValue(body, WarehouseApi.DrawRequest.class);
        return new WarehouseApi.DrawResult(request.lines().stream()
                .map(line -> new WarehouseApi.DrawResult.Issued("i-" + issueIds.incrementAndGet(),
                        line.feedingDate(), line.kg(), new BigDecimal("1.50")))
                .toList());
    }

    private void access(String tenant, String company, String accessId, String token, Instant createdAt) {
        String previous = TenantContext.getTenantId();
        String previousParent = TenantContext.getParentTenantId();
        TenantContext.clear();
        try {
            accessLinks.save(FeedAccessLink.builder().tenantId(tenant).companyId(company).batchId(BATCH)
                    .requestKey("req-" + accessId).requestBody("{}").accessId(accessId).feedToken(token)
                    .createdAt(createdAt).build());
        } finally {
            if (previous != null) {
                signIn(previous, previousParent);
            }
        }
    }

    private FeedDraw onlyDraw() {
        List<FeedDraw> all = draws.findAll();
        assertThat(all).hasSize(1);
        return all.get(0);
    }

    private void age(FeedDraw draw, int minutes) {
        jdbcTemplate.update("UPDATE feed_draws SET created_at = now() - make_interval(mins => ?) WHERE id = ?",
                minutes, draw.getId());
    }

    private void refuseFeedLogInserts() {
        jdbcTemplate.execute("CREATE OR REPLACE FUNCTION refuse_feed_log() RETURNS trigger AS $$ BEGIN "
                + "RAISE EXCEPTION 'disk full'; END; $$ LANGUAGE plpgsql");
        jdbcTemplate.execute("CREATE TRIGGER refuse_feed_logs BEFORE INSERT ON feed_logs "
                + "FOR EACH ROW EXECUTE FUNCTION refuse_feed_log()");
    }

    private List<String> links(String feedLogId) {
        return logIssues.findAll().stream().filter(link -> link.getFeedLogId().equals(feedLogId))
                .map(link -> link.getIssueId() + "=" + link.getKg().stripTrailingZeros().toPlainString()).toList();
    }

    private static BigDecimal argThatKg(String kg) {
        return org.mockito.ArgumentMatchers.argThat(value -> value != null && value.compareTo(new BigDecimal(kg)) == 0);
    }

    private static FeedLog feeding(double kg) {
        return FeedLog.builder().batchId(BATCH).date(DAY).feedType(FEED).amount(kg).time("07:00").build();
    }

    private static FeedLog edit(FeedLog log, LocalDate date, String feedType, Double amount) {
        return FeedLog.builder().batchId(log.getBatchId()).date(date).feedType(feedType).amount(amount)
                .time(log.getTime()).build();
    }

    private static <T> List<T> runTogether(int callers, Callable<T> call) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(callers);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<T>> futures = new ArrayList<>();
            for (int i = 0; i < callers; i++) {
                futures.add(pool.submit(() -> {
                    signIn(ACCOUNT, COMPANY);
                    try {
                        start.await();
                        return call.call();
                    } finally {
                        TenantContext.clear();
                    }
                }));
            }
            start.countDown();
            List<T> results = new ArrayList<>();
            for (Future<T> future : futures) {
                results.add(future.get(20, TimeUnit.SECONDS));
            }
            return results;
        } finally {
            pool.shutdownNow();
        }
    }

    private static void signIn(String tenant, String parent) {
        TenantContext.clear();
        // Set on every test thread: drawing needs a feeding role
        SecurityContextHolder.getContext()
                .setAuthentication(new TestingAuthenticationToken("feeder", "n/a", "ROLE_feeder"));
        TenantContext.setTenantId(tenant);
        if (parent != null) {
            TenantContext.setParentTenantId(parent);
        }
    }

    private static boolean retryable(Throwable error) {
        return error instanceof BusinessException refusal && refusal.isRetryable();
    }

    private static boolean isFinal(Throwable error) {
        return !retryable(error);
    }
}
