package com.cloudledger.costdetective.aws;

import software.amazon.awssdk.services.cloudwatch.CloudWatchClient;
import software.amazon.awssdk.services.cloudwatch.model.Datapoint;
import software.amazon.awssdk.services.cloudwatch.model.Dimension;
import software.amazon.awssdk.services.cloudwatch.model.GetMetricStatisticsRequest;
import software.amazon.awssdk.services.cloudwatch.model.Statistic;

import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Idle checks require a complete observation window. Missing, duplicated or
 * undersampled days are reported as "unknown", never as zero traffic.
 */
public final class MetricsSupport {

    public static final int OBSERVATION_DAYS = 14;
    public static final long DAILY_TRAFFIC_LIMIT = 1024L * 1024L;
    public static final int MIN_DAILY_SAMPLES = 288;

    private MetricsSupport() {
    }

    public static Instant[] observationWindow() {
        Instant end = Instant.now().atZone(ZoneOffset.UTC).truncatedTo(ChronoUnit.DAYS).toInstant();
        return new Instant[]{end.minus(OBSERVATION_DAYS, ChronoUnit.DAYS), end};
    }

    /**
     * @return one value per observation day, or null when coverage is incomplete.
     */
    public static List<Double> dailyMetric(CloudWatchClient client, String namespace, String metricName,
                                           String dimensionName, String resourceId, Statistic statistic,
                                           Instant start, Instant end) {
        var response = client.getMetricStatistics(GetMetricStatisticsRequest.builder()
                .namespace(namespace)
                .metricName(metricName)
                .dimensions(Dimension.builder().name(dimensionName).value(resourceId).build())
                .startTime(start)
                .endTime(end)
                .period(86400)
                .statistics(statistic, Statistic.SAMPLE_COUNT)
                .build());

        Map<Long, Double> buckets = new HashMap<>();
        for (Datapoint point : response.datapoints()) {
            Instant timestamp = point.timestamp();
            if (timestamp == null || timestamp.isBefore(start) || !timestamp.isBefore(end)) {
                continue;
            }
            long day = ChronoUnit.DAYS.between(start, timestamp);
            Double value = valueOf(point, statistic);
            Double samples = point.sampleCount();
            if (buckets.containsKey(day) || value == null || !Double.isFinite(value) || value < 0
                    || samples == null || !Double.isFinite(samples) || samples < MIN_DAILY_SAMPLES) {
                return null;
            }
            buckets.put(day, value);
        }
        long totalDays = ChronoUnit.DAYS.between(start, end);
        if (buckets.size() != totalDays) {
            return null;
        }
        List<Double> values = new ArrayList<>();
        for (long day = 0; day < totalDays; day++) {
            Double value = buckets.get(day);
            if (value == null) {
                return null;
            }
            values.add(value);
        }
        return values;
    }

    private static Double valueOf(Datapoint point, Statistic statistic) {
        return switch (statistic) {
            case MAXIMUM -> point.maximum();
            case SUM -> point.sum();
            case AVERAGE -> point.average();
            case MINIMUM -> point.minimum();
            default -> null;
        };
    }

    public static double max(List<Double> values) {
        return values.stream().mapToDouble(Double::doubleValue).max().orElse(0);
    }
}
