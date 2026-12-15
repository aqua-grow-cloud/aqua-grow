package com.aquagrow.mcp.service;

import com.aquagrow.mcp.client.FarmDataClient;
import com.aquagrow.mcp.model.MonitoringLog;
import com.aquagrow.mcp.model.SampleLog;
import com.aquagrow.mcp.service.LogViews.Page;
import com.aquagrow.mcp.service.LogViews.Window;
import lombok.RequiredArgsConstructor;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;

/**
 * Read-only water-quality and growth-sample tools. Samples are logged through preview_sample / confirm_sample.
 * Weights in sample logs are in grams. Rows come back without ids, with names, oldest first; every list
 * accepts a date range and a limit that keeps the newest rows.
 */
@Service
@RequiredArgsConstructor
public class MonitoringMcpService {

    private static final String FROM = "Only rows on or after this date, YYYY-MM-DD";
    private static final String TO = "Only rows on or before this date, YYYY-MM-DD";
    private static final String LIMIT = "Keep only the newest N rows (the answer says how many exist)";
    private static final String FISH = "Only samples of this fish type, by name (e.g. 'RC')";
    private static final String BATCH = "Batch id, batch name, or pond name (e.g. 'Pond 3')";

    private final FarmDataClient farmData;
    private final ResolverService resolver;

    @Tool(name = "list_monitoring_logs",
          description = "List water-quality readings (dissolved oxygen, pH, temperature, ammonia, salinity, turbidity) "
                  + "for the whole farm, oldest first. Prefer list_monitoring_logs_by_batch, or pass a date range or limit.")
    public Page<LogViews.Monitoring> listMonitoringLogs(
            @ToolParam(description = FROM, required = false) String fromDate,
            @ToolParam(description = TO, required = false) String toDate,
            @ToolParam(description = LIMIT, required = false) Integer limit) {
        Window window = Window.of(fromDate, toDate, limit);
        Map<String, String> batches = LogViews.batchNames(farmData);
        return LogViews.page(farmData.monitoringLogs(), MonitoringLog::getDate, window, m -> LogViews.monitoring(m, batches));
    }

    @Tool(name = "list_monitoring_logs_by_batch",
          description = "List the water-quality readings of one batch, oldest first.")
    public Page<LogViews.Monitoring> listMonitoringLogsByBatch(
            @ToolParam(description = BATCH) String batchId,
            @ToolParam(description = FROM, required = false) String fromDate,
            @ToolParam(description = TO, required = false) String toDate,
            @ToolParam(description = LIMIT, required = false) Integer limit) {
        Window window = Window.of(fromDate, toDate, limit);
        List<MonitoringLog> logs = farmData.monitoringLogsByBatch(resolver.resolveAnyBatch(batchId).id());
        return LogViews.page(logs, MonitoringLog::getDate, window, m -> LogViews.monitoring(m, null));
    }

    @Tool(name = "list_sample_logs",
          description = "List fish growth samples for the whole farm, oldest first (count, total and average weight in "
                  + "grams, length in cm, survival percent; the batch and fish type by name). Prefer "
                  + "list_sample_logs_by_batch, or pass a date range, fish type or limit.")
    public Page<LogViews.Sample> listSampleLogs(
            @ToolParam(description = FROM, required = false) String fromDate,
            @ToolParam(description = TO, required = false) String toDate,
            @ToolParam(description = FISH, required = false) String fishType,
            @ToolParam(description = LIMIT, required = false) Integer limit) {
        Window window = Window.of(fromDate, toDate, limit);
        Map<String, String> fishNames = LogViews.fishTypeNames(farmData);
        String fishId = LogViews.fishTypeId(fishType, fishNames);
        Map<String, String> batches = LogViews.batchNames(farmData);
        List<SampleLog> logs = onlyFishType(farmData.sampleLogs(), fishId);
        return LogViews.page(logs, SampleLog::getDate, window, s -> LogViews.sample(s, fishNames, batches));
    }

    @Tool(name = "list_sample_logs_by_batch",
          description = "List the growth samples of one batch, oldest first (weights in grams, fish type by name). "
                  + "Each entry is its own row; for the mean and spread per day use summarize_samples.")
    public Page<LogViews.Sample> listSampleLogsByBatch(
            @ToolParam(description = BATCH) String batchId,
            @ToolParam(description = FROM, required = false) String fromDate,
            @ToolParam(description = TO, required = false) String toDate,
            @ToolParam(description = FISH, required = false) String fishType,
            @ToolParam(description = LIMIT, required = false) Integer limit) {
        Window window = Window.of(fromDate, toDate, limit);
        Map<String, String> fishNames = LogViews.fishTypeNames(farmData);
        String fishId = LogViews.fishTypeId(fishType, fishNames);
        List<SampleLog> logs = onlyFishType(farmData.sampleLogsByBatch(resolver.resolveAnyBatch(batchId).id()), fishId);
        return LogViews.page(logs, SampleLog::getDate, window, s -> LogViews.sample(s, fishNames, null));
    }

    @Tool(name = "summarize_samples",
          description = "Summarise the growth samples of one batch per fish type and day: number of entries, fish "
                  + "weighed, weighted average weight, and the mean, standard deviation, minimum and maximum of the "
                  + "entries' average weights (grams). The deviation is between entries, not between single fish, and "
                  + "is empty when a day has one entry. Use this instead of reading every sample row.")
    public List<LogViews.SampleSummary> summarizeSamples(
            @ToolParam(description = BATCH) String batchId,
            @ToolParam(description = FISH, required = false) String fishType,
            @ToolParam(description = FROM, required = false) String fromDate,
            @ToolParam(description = TO, required = false) String toDate) {
        Window window = Window.of(fromDate, toDate, null);
        Map<String, String> fishNames = LogViews.fishTypeNames(farmData);
        String fishId = LogViews.fishTypeId(fishType, fishNames);
        List<SampleLog> logs = onlyFishType(farmData.sampleLogsByBatch(resolver.resolveAnyBatch(batchId).id()), fishId)
                .stream().filter(l -> window.contains(l.getDate())).toList();
        return LogViews.summarize(logs, fishNames);
    }

    private static List<SampleLog> onlyFishType(List<SampleLog> logs, String fishTypeId) {
        return fishTypeId == null ? logs
                : logs.stream().filter(l -> fishTypeId.equals(l.getFishTypeId())).toList();
    }
}
