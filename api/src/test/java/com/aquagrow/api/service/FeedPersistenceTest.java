package com.aquagrow.api.service;

import com.aquagrow.api.dto.BulkFeedLogRequest;
import com.aquagrow.api.exception.BusinessException;
import com.aquagrow.api.model.*;
import com.aquagrow.api.repository.*;
import com.aquagrow.api.security.TenantContext;
import com.aquagrow.api.support.PostgresTest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Feed logs and the stock they draw from, as committed to the database. */
@PostgresTest
@Import(FeedService.class)
class FeedPersistenceTest {

    private static final String TENANT = "tenant-1";
    private static final String FEED = "Grower";

    @Autowired private FeedService feedService;
    @Autowired private FeedLogRepository feedLogRepository;
    @Autowired private FeedStockRepository feedStockRepository;
    @Autowired private JdbcTemplate jdbcTemplate;

    private String stockId;

    @BeforeEach
    void setUp() {
        jdbcTemplate.execute("TRUNCATE feed_logs, feed_stock CASCADE");
        TenantContext.setTenantId(TENANT);
        stockId = feedStockRepository.save(FeedStock.builder()
                .feedType(FEED).currentStock(100.0).threshold(10.0).tenantId(TENANT).build()).getId();
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    @Test
    void createFeedLog_persistsLogAndDeductsStock() {
        feedService.createFeedLog(feeding(10));

        assertThat(amounts()).containsExactly(10.0);
        assertThat(stock()).isEqualTo(90);
    }

    @Test
    void createFeedLogsBulk_persistsEveryLogAndDeductsOnce() {
        feedService.createFeedLogsBulk(new BulkFeedLogRequest("batch-1", FEED, List.of(
                new BulkFeedLogRequest.Entry(LocalDate.now(), "07:00", 10.0),
                new BulkFeedLogRequest.Entry(LocalDate.now(), "17:00", 15.0))));

        assertThat(amounts()).containsExactlyInAnyOrder(10.0, 15.0);
        assertThat(stock()).isEqualTo(75);
    }

    @Test
    void updateFeedLog_persistsAmountAndStock() {
        String id = feedService.createFeedLog(feeding(10)).getId();

        feedService.updateFeedLog(id, feeding(25));

        assertThat(amounts()).containsExactly(25.0);
        assertThat(stock()).isEqualTo(75);
    }

    @Test
    void deleteFeedLog_removesLogAndRestoresStock() {
        String id = feedService.createFeedLog(feeding(10)).getId();

        feedService.deleteFeedLog(id);

        assertThat(amounts()).isEmpty();
        assertThat(stock()).isEqualTo(100);
    }

    @Test
    void createFeedLog_bySubTenant_deductsParentStock() {
        TenantContext.setTenantId("sub-1");
        TenantContext.setParentTenantId(TENANT);

        feedService.createFeedLog(feeding(10));

        TenantContext.clear();
        assertThat(feedLogRepository.findAll()).extracting(FeedLog::getTenantId).containsExactly("sub-1");
        assertThat(stock()).isEqualTo(90);
    }

    @Test
    void createFeedLog_overStock_savesNothing() {
        assertThatThrownBy(() -> feedService.createFeedLog(feeding(101))).isInstanceOf(BusinessException.class);

        assertThat(amounts()).isEmpty();
        assertThat(stock()).isEqualTo(100);
    }

    private FeedLog feeding(double amount) {
        return FeedLog.builder().batchId("batch-1").date(LocalDate.now()).feedType(FEED).amount(amount).build();
    }

    private List<Double> amounts() {
        return feedLogRepository.findAll().stream().map(FeedLog::getAmount).toList();
    }

    private double stock() {
        return feedStockRepository.findById(stockId).orElseThrow().getCurrentStock();
    }
}
