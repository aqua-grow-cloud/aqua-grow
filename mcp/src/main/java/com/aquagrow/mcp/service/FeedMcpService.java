package com.aquagrow.mcp.service;

import com.aquagrow.mcp.client.FarmDataClient;
import com.aquagrow.mcp.client.FeedAccessOverview;
import com.aquagrow.mcp.client.ToolUserException;
import com.aquagrow.mcp.model.FeedLog;
import com.aquagrow.mcp.model.FeedOrder;
import com.aquagrow.mcp.model.FeedStock;
import com.aquagrow.mcp.model.OrderStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * Read-only feed tools. Feed is logged through preview_feeding / confirm_feeding, which keep the stock in step.
 * Stock is what the API reports, so a sub-account sees the parent farm's shared stock. For a company switched on to
 * the feed warehouse it is what the warehouse has available to that company.
 */
@Service
@RequiredArgsConstructor
public class FeedMcpService {

    private final FarmDataClient farmData;
    private final ResolverService resolver;

    private static final String FROM = "Only rows on or after this date, YYYY-MM-DD";
    private static final String TO = "Only rows on or before this date, YYYY-MM-DD";
    private static final String LIMIT = "Keep only the newest N rows (the answer says how many exist)";

    @Tool(name = "list_feed_logs",
          description = "List feed logs for the whole farm, oldest first (batch, date, time, feed type, amount in kg). "
                  + "Prefer list_feed_logs_by_batch, or pass a date range or limit.")
    public LogViews.Page<LogViews.Feed> listFeedLogs(
            @ToolParam(description = FROM, required = false) String fromDate,
            @ToolParam(description = TO, required = false) String toDate,
            @ToolParam(description = LIMIT, required = false) Integer limit) {
        LogViews.Window window = LogViews.Window.of(fromDate, toDate, limit);
        java.util.Map<String, String> batches = LogViews.batchNames(farmData);
        return LogViews.page(farmData.feedLogs(), FeedLog::getDate, window, f -> LogViews.feed(f, batches));
    }

    @Tool(name = "list_feed_logs_by_batch",
          description = "List the feed logs of one batch, oldest first (date, time, feed type, amount in kg).")
    public LogViews.Page<LogViews.Feed> listFeedLogsByBatch(
            @ToolParam(description = "Batch id, batch name, or pond name (e.g. 'Pond 3')") String batchId,
            @ToolParam(description = FROM, required = false) String fromDate,
            @ToolParam(description = TO, required = false) String toDate,
            @ToolParam(description = LIMIT, required = false) Integer limit) {
        LogViews.Window window = LogViews.Window.of(fromDate, toDate, limit);
        List<FeedLog> logs = farmData.feedLogsByBatch(resolver.resolveAnyBatch(batchId).id());
        return LogViews.page(logs, FeedLog::getDate, window, f -> LogViews.feed(f, null));
    }

    @Tool(name = "list_feed_stock",
          description = "List current feed stock levels per feed type, with reorder thresholds and low-stock indicators. "
                  + "Sub-accounts see the parent farm's shared stock. A farm that feeds from the feed warehouse sees "
                  + "the kg of each feed type the warehouse has available to it.")
    public List<FeedStock> listFeedStock() {
        FeedAccessOverview access = farmData.feedAccess();
        if (!access.switchedOn()) {
            return farmData.feedStock();
        }
        if (!access.reachable()) {
            throw new ToolUserException("The feed warehouse cannot be reached, so what is available is not known. "
                    + "Try again in a few minutes.");
        }
        return access.availability().stream()
                .map(a -> FeedStock.builder().feedType(a.feedType()).currentStock(a.availableKg()).unit("kg").build())
                .toList();
    }

    @Tool(name = "get_low_stock_alerts",
          description = "List the feed types whose stock is below their reorder threshold.")
    public List<FeedStock> getLowStockAlerts() {
        if (farmData.feedAccess().switchedOn()) {
            throw new ToolUserException("This farm feeds from the feed warehouse, which keeps the stock, so there are "
                    + "no reorder thresholds here. Use list_feed_stock to see what is available.");
        }
        return farmData.lowStock();
    }

    @Tool(name = "list_feed_orders",
          description = "List all feed orders (quantities and status; orders carry no price).")
    public List<FeedOrder> listFeedOrders() {
        return farmData.feedOrders();
    }

    @Tool(name = "list_pending_feed_orders",
          description = "List the feed orders that are still PENDING.")
    public List<FeedOrder> listPendingFeedOrders() {
        return farmData.feedOrders().stream().filter(o -> o.getStatus() == OrderStatus.PENDING).toList();
    }
}
