package com.aquagrow.mcp.service;

import com.aquagrow.mcp.client.FarmDataClient;
import com.aquagrow.mcp.client.ToolUserException;
import com.aquagrow.mcp.model.Batch;
import com.aquagrow.mcp.model.FishType;
import com.aquagrow.mcp.model.MonitoringLog;
import com.aquagrow.mcp.model.SampleLog;
import com.aquagrow.mcp.service.LogViews.Page;
import com.aquagrow.mcp.service.ResolverService.ResolvedBatch;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class MonitoringMcpServiceTest {

    @Mock FarmDataClient farmData;
    @Mock ResolverService resolver;

    private MonitoringMcpService service;
    private final tools.jackson.databind.ObjectMapper json = tools.jackson.databind.json.JsonMapper.builder().build();

    @BeforeEach
    void setUp() {
        service = new MonitoringMcpService(farmData, resolver);
        lenient().when(resolver.resolveAnyBatch("pond 3"))
                .thenReturn(new ResolvedBatch("b-1", "Sept", List.of("Pond 3"), null, "Active"));
        lenient().when(farmData.fishTypes()).thenReturn(List.of(
                FishType.builder().id("ft-rc").name("RC").build(),
                FishType.builder().id("ft-katla").name("Katla").build()));
        lenient().when(farmData.batches()).thenReturn(List.of(Batch.builder().id("b-1").name("Sept").build()));
    }

    private static SampleLog sample(String date, String fishType, int count, double totalG) {
        return SampleLog.builder().id("s-" + date + count).batchId("b-1").tenantId("t-1").fishTypeId(fishType)
                .date(LocalDate.parse(date)).sampleCount(count).totalSampleWeight(totalG)
                .averageWeight(totalG / count).averageLength(0.0).survivalEstimate(100.0).build();
    }

    // ---- slimmer output (R2) ----

    @Test
    void sampleLogsByBatch_showFishTypeNamesAndLeaveOutIdsTenantAndEmptyFields() throws Exception {
        when(farmData.sampleLogsByBatch("b-1")).thenReturn(List.of(sample("2026-12-15", "ft-rc", 20, 4900)));

        Page<LogViews.Sample> page = service.listSampleLogsByBatch("pond 3", null, null, null, null);

        assertThat(page.total()).isEqualTo(1);
        LogViews.Sample row = page.rows().get(0);
        assertThat(row.fishType()).isEqualTo("RC");
        assertThat(row.count()).isEqualTo(20);
        assertThat(row.totalG()).isEqualTo(4900.0);
        assertThat(row.avgG()).isEqualTo(245.0);
        assertThat(row.lengthCm()).isNull();
        String output = json.writeValueAsString(page);
        assertThat(output).doesNotContain("tenant", "Id\"", "lengthCm", "s-2026").contains("\"fishType\":\"RC\"");
    }

    @Test
    void sampleLogsAcrossTheFarmNameTheirBatch() {
        when(farmData.sampleLogs()).thenReturn(List.of(sample("2026-12-15", "ft-rc", 20, 4900)));

        assertThat(service.listSampleLogs(null, null, null, null).rows().get(0).batch()).isEqualTo("Sept");
    }

    @Test
    void monitoringLogsLeaveOutIdsTenantAndReadingsThatWereNotTaken() throws Exception {
        MonitoringLog log = MonitoringLog.builder().id("m-1").batchId("b-1").tenantId("t-1")
                .date(LocalDate.of(2026, 10, 1)).doLevel(5.5).ph(7.4).build();
        when(farmData.monitoringLogsByBatch("b-1")).thenReturn(List.of(log));

        Page<LogViews.Monitoring> page = service.listMonitoringLogsByBatch("pond 3", null, null, null);

        assertThat(page.rows()).hasSize(1);
        assertThat(json.writeValueAsString(page)).contains("\"doLevel\":5.5", "\"ph\":7.4")
                .doesNotContain("tenant", "ammonia", "m-1");
    }

    // ---- filters and limits (R3) ----

    @Test
    void sampleLogsCanBeNarrowedToADateRange_endsIncluded() {
        when(farmData.sampleLogsByBatch("b-1")).thenReturn(List.of(
                sample("2026-12-01", "ft-rc", 20, 4000), sample("2026-12-04", "ft-rc", 20, 4200),
                sample("2026-12-10", "ft-rc", 20, 4400), sample("2026-12-15", "ft-rc", 20, 4900)));

        Page<LogViews.Sample> page = service.listSampleLogsByBatch("pond 3", "2026-12-04", "2026-12-10", null, null);

        assertThat(page.rows()).extracting(LogViews.Sample::date).containsExactly("2026-12-04", "2026-12-10");
        assertThat(page.total()).isEqualTo(2);
    }

    @Test
    void aLimitKeepsTheNewestRowsInDateOrderAndSaysHowManyThereAre() {
        when(farmData.sampleLogsByBatch("b-1")).thenReturn(List.of(
                sample("2026-12-01", "ft-rc", 20, 4000), sample("2026-12-04", "ft-rc", 20, 4200),
                sample("2026-12-10", "ft-rc", 20, 4400), sample("2026-12-15", "ft-rc", 20, 4900)));

        Page<LogViews.Sample> page = service.listSampleLogsByBatch("pond 3", null, null, null, 2);

        assertThat(page.rows()).extracting(LogViews.Sample::date).containsExactly("2026-12-10", "2026-12-15");
        assertThat(page.total()).isEqualTo(4);
        assertThat(page.shown()).isEqualTo(2);
        assertThat(page.note()).contains("newest 2 of 4");
    }

    @Test
    void withoutALimitEveryRowComesBackAndThereIsNoNote() {
        when(farmData.sampleLogsByBatch("b-1")).thenReturn(List.of(
                sample("2026-12-01", "ft-rc", 20, 4000), sample("2026-12-04", "ft-rc", 20, 4200)));

        Page<LogViews.Sample> page = service.listSampleLogsByBatch("pond 3", null, null, null, null);

        assertThat(page.rows()).hasSize(2);
        assertThat(page.note()).isNull();
    }

    @Test
    void sampleLogsCanBeNarrowedToOneFishTypeByName() {
        when(farmData.sampleLogsByBatch("b-1")).thenReturn(List.of(
                sample("2026-12-04", "ft-rc", 20, 4200), sample("2026-12-04", "ft-katla", 5, 6000)));

        assertThat(service.listSampleLogsByBatch("pond 3", null, null, "katla", null).rows())
                .extracting(LogViews.Sample::fishType).containsExactly("Katla");
    }

    @Test
    void anUnknownFishTypeListsTheKnownOnes() {
        assertThatThrownBy(() -> service.listSampleLogsByBatch("pond 3", null, null, "Trout", null))
                .isInstanceOf(ToolUserException.class).hasMessageContaining("Trout").hasMessageContaining("RC")
                .hasMessageContaining("Katla");
    }

    @Test
    void badDatesAndLimitsAreExplainedNotIgnored() {
        assertThatThrownBy(() -> service.listSampleLogsByBatch("pond 3", "15/12/2026", null, null, null))
                .isInstanceOf(ToolUserException.class).hasMessageContaining("YYYY-MM-DD");
        assertThatThrownBy(() -> service.listSampleLogsByBatch("pond 3", "2026-12-10", "2026-12-01", null, null))
                .isInstanceOf(ToolUserException.class).hasMessageContaining("fromDate");
        assertThatThrownBy(() -> service.listSampleLogsByBatch("pond 3", null, null, null, 0))
                .isInstanceOf(ToolUserException.class).hasMessageContaining("limit");
    }

    @Test
    void monitoringLogsAcceptTheSameFilters() {
        MonitoringLog old = MonitoringLog.builder().batchId("b-1").date(LocalDate.of(2026, 10, 1)).doLevel(5.0).build();
        MonitoringLog recent = MonitoringLog.builder().batchId("b-1").date(LocalDate.of(2026, 12, 1)).doLevel(6.0).build();
        when(farmData.monitoringLogsByBatch("b-1")).thenReturn(List.of(old, recent));

        assertThat(service.listMonitoringLogsByBatch("pond 3", "2026-11-01", null, null).rows())
                .extracting(LogViews.Monitoring::date).containsExactly("2026-12-01");
        assertThat(service.listMonitoringLogsByBatch("pond 3", null, null, 1).rows())
                .extracting(LogViews.Monitoring::date).containsExactly("2026-12-01");
    }

    // ---- summary (R4) ----

    @Test
    void summarizeSamplesGivesMeanAndSpreadPerFishTypeAndDate() {
        when(farmData.sampleLogsByBatch("b-1")).thenReturn(List.of(
                sample("2026-12-15", "ft-rc", 20, 4900), sample("2026-12-15", "ft-rc", 20, 3900),
                sample("2026-12-15", "ft-rc", 20, 3900), sample("2026-12-15", "ft-rc", 20, 4200),
                sample("2026-12-15", "ft-rc", 40, 7400), sample("2026-12-15", "ft-rc", 40, 7700),
                sample("2026-12-15", "ft-rc", 31, 5400),
                sample("2026-12-04", "ft-rc", 50, 8300)));

        List<LogViews.SampleSummary> summary = service.summarizeSamples("pond 3", null, null, null);

        assertThat(summary).hasSize(2);
        assertThat(summary.get(0).date()).isEqualTo("2026-12-04");
        assertThat(summary.get(0).entries()).isEqualTo(1);
        assertThat(summary.get(0).sdOfEntriesG()).isNull(); // one entry has no spread
        LogViews.SampleSummary today = summary.get(1);
        assertThat(today.fishType()).isEqualTo("RC");
        assertThat(today.entries()).isEqualTo(7);
        assertThat(today.fish()).isEqualTo(191);
        assertThat(today.weightedAvgG()).isCloseTo(195.81, within(0.01));
        assertThat(today.meanOfEntriesG()).isCloseTo(199.53, within(0.01));
        assertThat(today.sdOfEntriesG()).isCloseTo(22.8, within(0.05));
        assertThat(today.minG()).isCloseTo(174.19, within(0.01));
        assertThat(today.maxG()).isEqualTo(245.0);
    }

    @Test
    void summarizeSamplesRespectsTheDateRangeAndFishType() {
        when(farmData.sampleLogsByBatch("b-1")).thenReturn(List.of(
                sample("2026-12-04", "ft-rc", 20, 4200), sample("2026-12-15", "ft-rc", 20, 4900),
                sample("2026-12-15", "ft-katla", 5, 6000)));

        assertThat(service.summarizeSamples("pond 3", "katla", "2026-12-10", null))
                .extracting(LogViews.SampleSummary::fishType, LogViews.SampleSummary::date)
                .containsExactly(org.assertj.core.api.Assertions.tuple("Katla", "2026-12-15"));
    }
}
