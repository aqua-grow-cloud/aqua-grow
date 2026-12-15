package com.aquagrow.api.dto;

import lombok.Builder;
import lombok.Data;

import java.time.LocalDate;
import java.util.List;

/**
 * Growth analysis for ONE fish type within ONE batch. Only that batch's samples are used, so samples of other
 * (for example closed) batches never change the figures. All weights are in grams.
 *
 * Returned by GET /api/sample-logs/batch/{batchId}/fish-type/{fishTypeId}/growth
 */
@Data
@Builder
public class BatchFishTypeGrowth {

    private String batchId;
    private String fishTypeId;

    /** Number of sample log entries used. */
    private int entryCount;

    /** Number of distinct weighing days. Entries of the same day count as one weighing. */
    private int weighingCount;

    /** Weighted average weight on the latest weighing day, null without samples. */
    private Double latestAverageWeight;
    private LocalDate latestSampleDate;

    /** Grams per day from the first to the latest weighing day, null with fewer than two weighing days. */
    private Double overallGrowthGramsPerDay;

    /** One point per weighing day, oldest first. */
    private List<Point> points;

    @Data
    @Builder
    public static class Point {
        private LocalDate date;
        private int entryCount;
        /** Fish weighed that day, over all entries. */
        private int sampleCount;
        /** Plain mean of the entries' average weights. */
        private double meanOfAverages;
        /** Σ weight / Σ fish over the entries; equals meanOfAverages when every entry weighed the same count. */
        private double weightedAverage;
        /** Grams per day since the previous weighing day (on weightedAverage), null for the first point. */
        private Double growthGramsPerDay;
    }
}
