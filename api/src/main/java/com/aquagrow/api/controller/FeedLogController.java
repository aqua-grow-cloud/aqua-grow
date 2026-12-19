package com.aquagrow.api.controller;

import com.aquagrow.api.dto.BulkFeedLogRequest;
import com.aquagrow.api.dto.BulkFeedLogResponse;
import com.aquagrow.api.model.FeedLog;
import com.aquagrow.api.model.FeedStock;
import com.aquagrow.api.service.FeedService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * REST controller for feed logs and feed consumption analytics.
 * Delegates all business logic to FeedService.
 */
@RestController
@RequestMapping("/api/feed-logs")
@RequiredArgsConstructor
@CrossOrigin(origins = "*")
@Slf4j
public class FeedLogController {

    private static final String IDEMPOTENCY_KEY = "Idempotency-Key";

    private final FeedService feedService;

    @GetMapping
    public List<FeedLog> getAllFeedLogs() {
        return feedService.getAllFeedLogs();
    }

    /*
     * The writes take an optional Idempotency-Key, passed on to the feed warehouse for a company that feeds from it,
     * so that a retried click stays one feeding. Without one, the service makes one up. They run without an open
     * session (WarehousePaths), so that no database connection is held while the warehouse answers.
     */

    @PostMapping
    public FeedLog logFeed(@RequestHeader(value = IDEMPOTENCY_KEY, required = false) String idempotencyKey,
                           @RequestBody FeedLog feedLog) {
        return idempotencyKey == null ? feedService.createFeedLog(feedLog)
                : feedService.createFeedLog(feedLog, idempotencyKey);
    }

    /** Logs several feedings atomically: one stock deduction, or one warehouse draw. */
    @PostMapping("/bulk")
    public BulkFeedLogResponse logFeedBulk(
            @RequestHeader(value = IDEMPOTENCY_KEY, required = false) String idempotencyKey,
            @RequestBody BulkFeedLogRequest request) {
        return idempotencyKey == null ? feedService.createFeedLogsBulk(request)
                : feedService.createFeedLogsBulk(request, idempotencyKey);
    }

    @PutMapping("/{id}")
    public FeedLog updateFeedLog(@RequestHeader(value = IDEMPOTENCY_KEY, required = false) String idempotencyKey,
                                 @PathVariable String id, @RequestBody FeedLog feedLog) {
        return idempotencyKey == null ? feedService.updateFeedLog(id, feedLog)
                : feedService.updateFeedLog(id, feedLog, idempotencyKey);
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deleteFeedLog(
            @RequestHeader(value = IDEMPOTENCY_KEY, required = false) String idempotencyKey,
            @PathVariable String id) {
        if (idempotencyKey == null) {
            feedService.deleteFeedLog(id);
        } else {
            feedService.deleteFeedLog(id, idempotencyKey);
        }
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/batch/{batchId}")
    public List<FeedLog> getFeedLogsByBatch(@PathVariable String batchId) {
        return feedService.getFeedLogsByBatch(batchId);
    }

    @GetMapping("/batch/{batchId}/total")
    public Double getTotalFeedConsumed(@PathVariable String batchId) {
        return feedService.calculateTotalFeedConsumed(batchId);
    }

    @GetMapping("/batch/{batchId}/total-range")
    public Double getFeedConsumedInDateRange(
            @PathVariable String batchId,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate) {
        return feedService.calculateFeedConsumedInDateRange(batchId, startDate, endDate);
    }

    @GetMapping("/batch/{batchId}/breakdown")
    public Map<String, Double> getFeedBreakdownByType(@PathVariable String batchId) {
        return feedService.calculateFeedBreakdownByType(batchId);
    }

    @GetMapping("/batch/{batchId}/average-daily")
    public Double getAverageDailyFeed(@PathVariable String batchId) {
        return feedService.calculateAverageDailyFeed(batchId);
    }

    @GetMapping("/batch/{batchId}/fcr")
    public Double calculateFCR(
            @PathVariable String batchId,
            @RequestParam Double totalFeedKg,
            @RequestParam Double initialBiomassKg,
            @RequestParam Double currentBiomassKg) {
        return feedService.calculateFCR(batchId, totalFeedKg, initialBiomassKg, currentBiomassKg);
    }

    @GetMapping("/low-stock-alerts")
    public List<FeedStock> getLowStockAlerts() {
        return feedService.getLowStockAlerts();
    }
}
