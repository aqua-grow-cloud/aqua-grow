package com.aquagrow.mcp.service;

import com.aquagrow.mcp.client.FarmDataClient;
import com.aquagrow.mcp.client.FeedAccessOverview;
import com.aquagrow.mcp.client.ToolUserException;
import com.aquagrow.mcp.model.*;
import com.aquagrow.mcp.security.TenantContext;
import com.aquagrow.mcp.service.ResolverService.ResolvedBatch;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class FeedMcpServiceTest {

    @Mock FarmDataClient farmData;
    @Mock ResolverService resolver;
    private FeedMcpService service;
    private final tools.jackson.databind.ObjectMapper json = tools.jackson.databind.json.JsonMapper.builder().build();

    @BeforeEach
    void setUp() {
        service = new FeedMcpService(farmData, resolver);
        org.mockito.Mockito.lenient().when(farmData.feedAccess()).thenReturn(FeedAccessOverview.OFF);
    }

    private void givenBatch() {
        when(resolver.resolveAnyBatch("pond 3")).thenReturn(new ResolvedBatch("b-1", "Sept", List.of("Pond 3"), null, "Active"));
    }

    @Test
    void feedLogs_areSlimAndNameTheBatchAcrossTheFarm() throws Exception {
        FeedLog log = FeedLog.builder().id("f-1").tenantId("t-1").batchId("b-1").date(LocalDate.of(2026, 10, 1))
                .feedType("King").amount(10.0).time("09:00").build();
        when(farmData.feedLogs()).thenReturn(List.of(log));
        when(farmData.batches()).thenReturn(List.of(Batch.builder().id("b-1").name("Sept").build()));

        LogViews.Page<LogViews.Feed> page = service.listFeedLogs(null, null, null);

        assertThat(page.rows()).containsExactly(new LogViews.Feed("Sept", "2026-10-01", "09:00", "King", 10.0));
        assertThat(json.writeValueAsString(page)).doesNotContain("tenant", "f-1", "b-1");
    }

    @Test
    void feedLogsOfOneBatch_leaveOutTheBatchAndAcceptFilters() {
        givenBatch();
        when(farmData.feedLogsByBatch("b-1")).thenReturn(List.of(
                FeedLog.builder().batchId("b-1").date(LocalDate.of(2026, 10, 1)).feedType("King").amount(10.0).build(),
                FeedLog.builder().batchId("b-1").date(LocalDate.of(2026, 10, 2)).feedType("King").amount(11.0).build(),
                FeedLog.builder().batchId("b-1").date(LocalDate.of(2026, 10, 3)).feedType("King").amount(12.0).build()));

        LogViews.Page<LogViews.Feed> all = service.listFeedLogsByBatch("pond 3", null, null, null);
        LogViews.Page<LogViews.Feed> newest = service.listFeedLogsByBatch("pond 3", "2026-10-02", null, 1);

        assertThat(all.rows()).hasSize(3).allSatisfy(r -> assertThat(r.batch()).isNull());
        assertThat(newest.rows()).extracting(LogViews.Feed::kg).containsExactly(12.0);
        assertThat(newest.total()).isEqualTo(2);
        assertThat(newest.note()).contains("newest 1 of 2");
    }

    @Test
    void feedStock_andLowStockAlerts() {
        FeedStock ok = FeedStock.builder().feedType("King").currentStock(500.0).threshold(100.0).build();
        FeedStock low = FeedStock.builder().feedType("Starter").currentStock(5.0).threshold(100.0).build();
        when(farmData.feedStock()).thenReturn(List.of(ok, low));
        when(farmData.lowStock()).thenReturn(List.of(low));

        assertThat(service.listFeedStock()).containsExactly(ok, low);
        assertThat(service.getLowStockAlerts()).containsExactly(low);
    }

    @Test
    void feedStock_switchedOn_isWhatTheWarehouseHasAvailableToTheCompany() {
        when(farmData.feedAccess()).thenReturn(new FeedAccessOverview(true, true,
                List.of(new FeedAccessOverview.Availability("Grower 3mm", 500.0)), List.of()));

        assertThat(service.listFeedStock()).containsExactly(
                FeedStock.builder().feedType("Grower 3mm").currentStock(500.0).unit("kg").build());
        assertThatThrownBy(service::getLowStockAlerts).isInstanceOf(ToolUserException.class)
                .hasMessageContaining("warehouse");
        verify(farmData, never()).feedStock();
        verify(farmData, never()).lowStock();
    }

    @Test
    void feedStock_switchedOnWithTheWarehouseDown_saysSoRatherThanShowingNone() {
        when(farmData.feedAccess()).thenReturn(new FeedAccessOverview(true, false, List.of(), List.of()));

        assertThatThrownBy(service::listFeedStock).isInstanceOf(ToolUserException.class)
                .hasMessageContaining("cannot be reached");
    }

    @Test
    void feedOrders_allAndOnlyPending() {
        FeedOrder pending = FeedOrder.builder().id("o-1").feedType("King").quantity(500.0).status(OrderStatus.PENDING).supplierId("s").orderDate(LocalDateTime.now()).build();
        FeedOrder received = FeedOrder.builder().id("o-2").feedType("King").quantity(100.0).status(OrderStatus.RECEIVED).supplierId("s").orderDate(LocalDateTime.now()).build();
        when(farmData.feedOrders()).thenReturn(List.of(pending, received));

        assertThat(service.listFeedOrders()).containsExactly(pending, received);
        assertThat(service.listPendingFeedOrders()).containsExactly(pending);
    }

    @Test
    void anAmbiguousBatchNameIsReportedNotGuessed() {
        when(resolver.resolveAnyBatch("tilapia")).thenThrow(new ResolverService.AmbiguousReferenceException("More than one batch"));

        assertThatThrownBy(() -> service.listFeedLogsByBatch("tilapia", null, null, null)).isInstanceOf(ResolverService.AmbiguousReferenceException.class);
        verify(farmData, never()).feedLogsByBatch("tilapia");
    }
}
