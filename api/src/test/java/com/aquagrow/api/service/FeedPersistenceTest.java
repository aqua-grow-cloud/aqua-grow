package com.aquagrow.api.service;

import com.aquagrow.api.dto.BulkFeedLogRequest;
import com.aquagrow.api.exception.BusinessException;
import com.aquagrow.api.model.*;
import com.aquagrow.api.repository.*;
import com.aquagrow.api.security.TenantContext;
import com.aquagrow.api.support.PostgresTest;
import jakarta.persistence.EntityManager;
import org.hibernate.Session;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDate;
import java.util.List;
import java.util.function.Supplier;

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
    @Autowired private PlatformTransactionManager transactionManager;
    @Autowired private EntityManager entityManager;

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
        asSubTenant(() -> feedService.createFeedLog(feeding(10)));

        assertThat(feedLogRepository.findAll()).extracting(FeedLog::getTenantId).containsExactly("sub-1");
        assertThat(stock()).isEqualTo(90);
    }

    @Test
    void updateAndDeleteFeedLog_bySubTenant_adjustParentStock() {
        String id = asSubTenant(() -> feedService.createFeedLog(feeding(10))).getId();

        asSubTenant(() -> feedService.updateFeedLog(id, feeding(25)));
        assertThat(stock()).isEqualTo(75);

        asSubTenant(() -> {
            feedService.deleteFeedLog(id);
            return null;
        });
        assertThat(amounts()).isEmpty();
        assertThat(stock()).isEqualTo(100);
    }

    /**
     * Runs one committed request as a sub-account of the tenant, with the tenant filter already on for it,
     * as {@code TenantAspect} leaves it in production. Without the filter a service that forgot to widen it
     * to the parent's stock would still pass.
     */
    private <T> T asSubTenant(Supplier<T> request) {
        TenantContext.setTenantId("sub-1");
        TenantContext.setParentTenantId(TENANT);
        try {
            return new TransactionTemplate(transactionManager).execute(status -> {
                entityManager.unwrap(Session.class).enableFilter("tenantFilter").setParameter("tenantId", "sub-1");
                return request.get();
            });
        } finally {
            // Assertions then read with no caller: the tenant guard would refuse the parent the sub-account's logs.
            TenantContext.clear();
        }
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
