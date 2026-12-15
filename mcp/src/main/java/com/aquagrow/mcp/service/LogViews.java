package com.aquagrow.mcp.service;

import com.aquagrow.mcp.client.FarmDataClient;
import com.aquagrow.mcp.client.ToolUserException;
import com.aquagrow.mcp.model.FeedLog;
import com.aquagrow.mcp.model.FishType;
import com.aquagrow.mcp.model.MonitoringLog;
import com.aquagrow.mcp.model.SampleLog;
import com.fasterxml.jackson.annotation.JsonInclude;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * What the model reads for log lists: no ids, no tenant, no empty fields, names instead of UUIDs.
 * Every list tool filters by date, optionally keeps only the newest rows, and says how many rows exist.
 */
public final class LogViews {

    private LogViews() {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Page<T>(int total, int shown, String note, List<T> rows) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Sample(String batch, String date, String fishType, Integer count, Double totalG, Double avgG,
                         Double lengthCm, Double survivalPct) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Monitoring(String batch, String date, Double doLevel, Double ph, Double temperature,
                             Double ammonia, Double salinity, Double turbidity) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Feed(String batch, String date, String time, String feedType, Double kg) {
    }

    /** Spread of the per-entry average weights of one fish type on one day (not of single fish). */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record SampleSummary(String fishType, String date, int entries, int fish, Double weightedAvgG,
                                Double meanOfEntriesG, Double sdOfEntriesG, Double minG, Double maxG) {
    }

    /** Date range and row limit, checked once so every list tool explains bad input the same way. */
    public record Window(LocalDate from, LocalDate to, Integer limit) {

        public static Window of(String fromDate, String toDate, Integer limit) {
            LocalDate from = parse("fromDate", fromDate);
            LocalDate to = parse("toDate", toDate);
            if (from != null && to != null && from.isAfter(to)) {
                throw new ToolUserException("fromDate " + from + " is after toDate " + to + ".");
            }
            if (limit != null && limit <= 0) {
                throw new ToolUserException("limit must be 1 or more (it keeps the newest rows).");
            }
            return new Window(from, to, limit);
        }

        boolean contains(LocalDate date) {
            if (from == null && to == null) {
                return true;
            }
            return date != null && (from == null || !date.isBefore(from)) && (to == null || !date.isAfter(to));
        }

        private static LocalDate parse(String name, String value) {
            if (value == null || value.isBlank()) {
                return null;
            }
            try {
                return LocalDate.parse(value.trim());
            } catch (DateTimeParseException e) {
                throw new ToolUserException(name + " '" + value + "' is not a valid date. Use the format YYYY-MM-DD.");
            }
        }
    }

    /** Filters by the window, orders oldest to newest, and keeps the newest {@code limit} rows. */
    static <S, V> Page<V> page(List<S> source, Function<S, LocalDate> dateOf, Window window, Function<S, V> view) {
        List<S> inRange = source.stream().filter(s -> window.contains(dateOf.apply(s)))
                .sorted(Comparator.comparing(dateOf, Comparator.nullsFirst(Comparator.naturalOrder())))
                .toList();
        int total = inRange.size();
        List<S> kept = inRange;
        String note = null;
        if (window.limit() != null && window.limit() < total) {
            kept = inRange.subList(total - window.limit(), total);
            note = "Showing the newest " + window.limit() + " of " + total
                    + " rows; use fromDate or a larger limit to see more.";
        }
        return new Page<>(total, kept.size(), note, kept.stream().map(view).toList());
    }

    static Map<String, String> fishTypeNames(FarmDataClient farmData) {
        return farmData.fishTypes().stream()
                .collect(Collectors.toMap(FishType::getId, FishType::getName, (a, b) -> a, LinkedHashMap::new));
    }

    /** The id of the fish type the user named (by name or id), or an error listing the known names. */
    static String fishTypeId(String reference, Map<String, String> names) {
        if (reference == null || reference.isBlank()) {
            return null;
        }
        String wanted = reference.trim();
        for (Map.Entry<String, String> e : names.entrySet()) {
            if (e.getKey().equals(wanted) || (e.getValue() != null && e.getValue().equalsIgnoreCase(wanted))) {
                return e.getKey();
            }
        }
        throw new ToolUserException("Unknown fish type '" + reference + "'. Known fish types: "
                + String.join(", ", names.values()) + ".");
    }

    static Map<String, String> batchNames(FarmDataClient farmData) {
        return farmData.batches().stream().collect(Collectors.toMap(
                com.aquagrow.mcp.model.Batch::getId, b -> b.getName() == null ? b.getId() : b.getName(),
                (a, b) -> a, LinkedHashMap::new));
    }

    static Sample sample(SampleLog s, Map<String, String> fishNames, Map<String, String> batchNames) {
        return new Sample(batchNames == null ? null : batchNames.getOrDefault(s.getBatchId(), s.getBatchId()),
                str(s.getDate()), fishName(s.getFishTypeId(), fishNames), s.getSampleCount(),
                round(s.getTotalSampleWeight()), round(averageOf(s)), positive(s.getAverageLength()),
                positive(s.getSurvivalEstimate()));
    }

    static Monitoring monitoring(MonitoringLog m, Map<String, String> batchNames) {
        return new Monitoring(batchNames == null ? null : batchNames.getOrDefault(m.getBatchId(), m.getBatchId()),
                str(m.getDate()), m.getDoLevel(), m.getPh(), m.getTemperature(), m.getAmmonia(), m.getSalinity(),
                m.getTurbidity());
    }

    static Feed feed(FeedLog f, Map<String, String> batchNames) {
        return new Feed(batchNames == null ? null : batchNames.getOrDefault(f.getBatchId(), f.getBatchId()),
                str(f.getDate()), blankToNull(f.getTime()), f.getFeedType(), f.getAmount());
    }

    static List<SampleSummary> summarize(List<SampleLog> logs, Map<String, String> fishNames) {
        record Key(String date, String fishType) {
        }
        Map<Key, List<SampleLog>> groups = new LinkedHashMap<>();
        logs.stream().sorted(Comparator.comparing(SampleLog::getDate, Comparator.nullsFirst(Comparator.naturalOrder())))
                .forEach(l -> groups.computeIfAbsent(
                        new Key(str(l.getDate()), fishName(l.getFishTypeId(), fishNames)), k -> new ArrayList<>()).add(l));
        List<SampleSummary> result = new ArrayList<>();
        groups.entrySet().stream()
                .sorted(Map.Entry.<Key, List<SampleLog>>comparingByKey(
                        Comparator.comparing(Key::date, Comparator.nullsFirst(Comparator.naturalOrder()))
                                .thenComparing(Key::fishType, Comparator.nullsFirst(Comparator.naturalOrder()))))
                .forEach(e -> result.add(summaryOf(e.getKey().fishType(), e.getKey().date(), e.getValue())));
        return result;
    }

    private static SampleSummary summaryOf(String fishType, String date, List<SampleLog> group) {
        List<Double> averages = group.stream().map(LogViews::averageOf).filter(a -> a != null).toList();
        int fish = group.stream().mapToInt(l -> l.getSampleCount() == null ? 0 : l.getSampleCount()).sum();
        double totalG = group.stream().mapToDouble(l -> l.getTotalSampleWeight() == null ? 0 : l.getTotalSampleWeight()).sum();
        Double weighted = fish > 0 && totalG > 0 ? round(totalG / fish) : null;
        if (averages.isEmpty()) {
            return new SampleSummary(fishType, date, group.size(), fish, weighted, null, null, null, null);
        }
        double mean = averages.stream().mapToDouble(Double::doubleValue).average().orElse(0);
        Double sd = null;
        if (averages.size() > 1) {
            double sumSquares = averages.stream().mapToDouble(a -> (a - mean) * (a - mean)).sum();
            sd = round(Math.sqrt(sumSquares / (averages.size() - 1)));
        }
        return new SampleSummary(fishType, date, group.size(), fish, weighted, round(mean), sd,
                round(averages.stream().mapToDouble(Double::doubleValue).min().orElse(0)),
                round(averages.stream().mapToDouble(Double::doubleValue).max().orElse(0)));
    }

    private static Double averageOf(SampleLog s) {
        if (s.getAverageWeight() != null) {
            return s.getAverageWeight();
        }
        if (s.getTotalSampleWeight() != null && s.getSampleCount() != null && s.getSampleCount() > 0) {
            return s.getTotalSampleWeight() / s.getSampleCount();
        }
        return null;
    }

    private static String fishName(String id, Map<String, String> names) {
        return id == null ? null : names.getOrDefault(id, id);
    }

    private static String str(LocalDate date) {
        return date == null ? null : date.toString();
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s;
    }

    private static Double positive(Double v) {
        return v == null || !(v > 0) ? null : v;
    }

    static Double round(Double v) {
        return v == null ? null : BigDecimal.valueOf(v).setScale(2, RoundingMode.HALF_UP).doubleValue();
    }
}
