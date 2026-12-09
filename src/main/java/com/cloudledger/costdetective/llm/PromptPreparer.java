package com.cloudledger.costdetective.llm;

import com.cloudledger.costdetective.model.Finding;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.*;

/**
 * Builds the only payload ever sent to the model. Resource names, tags and raw
 * descriptions are replaced by fixed rule text, numeric details are clamped,
 * and totals are recomputed from the findings.
 */
public final class PromptPreparer {

    private static final Map<String, String[]> RULE_TEXT = Map.ofEntries(
            Map.entry("ebs_unattached", new String[]{"ebs", "Unattached EBS volume",
                    "An available storage volume has no attachments."}),
            Map.entry("eip_unused", new String[]{"eip", "Unassociated Elastic IP",
                    "An allocated public address has no association."}),
            Map.entry("ec2_idle", new String[]{"ec2", "Potentially idle EC2 instance",
                    "Compute utilization stayed below the scanner's CPU and network thresholds over its observation window."}),
            Map.entry("nat_idle", new String[]{"nat", "Potentially idle NAT Gateway",
                    "Gateway traffic stayed below the scanner's threshold over its observation window."}),
            Map.entry("logs_no_retention", new String[]{"logs", "CloudWatch log group has no retention",
                    "Logs are retained indefinitely. Savings from changing retention have not been quantified."}),
            Map.entry("load_balancer_idle", new String[]{"load_balancer", "Potentially idle load balancer",
                    "No requests or flows were observed across a complete observation window; review failover and network dependencies."}),
            Map.entry("snapshots_old", new String[]{"snapshot", "Old snapshot review candidate",
                    "Snapshot age warrants retention and recovery review. Age alone does not establish waste or deletion savings."}),
            Map.entry("rds_dev", new String[]{"rds", "Development RDS scheduling review",
                    "An explicit environment tag identifies a non-production database. Savings require an approved workload schedule and are not yet quantified."})
    );

    private static final Map<String, Double> NUMERIC_DETAILS = Map.of(
            "size_gib", 1e9, "stored_bytes", 1e18, "observation_days", 365.0,
            "cpu_max_percent", 100.0, "network_max_daily_bytes", 1e18, "age_days", 365000.0);

    private static final Set<String> VOLUME_TYPES =
            Set.of("gp2", "gp3", "io1", "io2", "sc1", "st1", "standard");
    private static final String INSTANCE_TYPE =
            "[a-z][0-9][a-z0-9]{0,5}\\.(nano|micro|small|medium|large|xlarge|[1-9][0-9]{0,2}xlarge|metal)";
    private static final String RESOURCE_ID = "(?:vol|i|nat|eipalloc)-(?:[0-9a-f]{8}|[0-9a-f]{17})";
    private static final String REGION = "[a-z]{2}(?:-[a-z]+)+-[0-9]";

    private PromptPreparer() {
    }

    public static Map<String, Object> prepare(List<Finding> findings, int skippedChecksCount) {
        if (skippedChecksCount < 0) {
            throw new IllegalArgumentException("Skipped checks count must be a nonnegative integer");
        }
        List<Map<String, Object>> clean = new ArrayList<>();
        Set<Long> ids = new HashSet<>();
        for (Finding finding : findings) {
            Long id = finding.getId();
            if (id == null || id <= 0 || !ids.add(id)) {
                throw new IllegalArgumentException("Findings require unique positive integer IDs");
            }
            String[] text = RULE_TEXT.getOrDefault(finding.getRuleId(),
                    new String[]{"resource", "Scanner finding",
                            "A deterministic check found an issue. Review the linked finding."});
            String resourceId = finding.getResourceId() != null && finding.getResourceId().matches(RESOURCE_ID)
                    ? finding.getResourceId() : "resource-" + id;
            String region = finding.getRegion() != null && finding.getRegion().matches(REGION)
                    ? finding.getRegion() : "unknown";
            String severity = Set.of("high", "medium", "low").contains(finding.getSeverity())
                    ? finding.getSeverity() : "unknown";

            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", id);
            item.put("resource_id", resourceId);
            item.put("resource_type", text[0]);
            item.put("region", region);
            item.put("severity", severity);
            item.put("title", text[1]);
            item.put("description", text[2]);
            item.put("savings_monthly", monetaryValue(finding.getSavingsMonthly()).toPlainString());
            item.put("details", minimalDetails(finding.getDetails()));
            clean.add(item);
        }

        BigDecimal total = clean.stream()
                .map(item -> new BigDecimal((String) item.get("savings_monthly")))
                .reduce(BigDecimal.ZERO.setScale(2), BigDecimal::add);

        Map<String, Object> aggregates = new LinkedHashMap<>();
        aggregates.put("currency", "USD");
        aggregates.put("findings_count", clean.size());
        aggregates.put("savings_monthly", total.toPlainString());
        aggregates.put("skipped_checks_count", skippedChecksCount);
        for (String field : List.of("region", "severity", "resource_type")) {
            Map<String, Map<String, Object>> groups = new TreeMap<>();
            for (Map<String, Object> item : clean) {
                String key = String.valueOf(item.get(field));
                Map<String, Object> group = groups.computeIfAbsent(key, ignored -> {
                    Map<String, Object> value = new LinkedHashMap<>();
                    value.put("findings_count", 0);
                    value.put("savings_monthly", BigDecimal.ZERO.setScale(2));
                    return value;
                });
                group.put("findings_count", ((Integer) group.get("findings_count")) + 1);
                group.put("savings_monthly", ((BigDecimal) group.get("savings_monthly"))
                        .add(new BigDecimal((String) item.get("savings_monthly"))));
            }
            Map<String, Object> serialized = new LinkedHashMap<>();
            groups.forEach((key, value) -> {
                Map<String, Object> copy = new LinkedHashMap<>(value);
                copy.put("savings_monthly", ((BigDecimal) value.get("savings_monthly")).toPlainString());
                serialized.put(key, copy);
            });
            aggregates.put("by_" + field, serialized);
        }

        clean.sort(Comparator
                .comparing((Map<String, Object> item) -> new BigDecimal((String) item.get("savings_monthly")))
                .reversed()
                .thenComparing(item -> (Long) item.get("id")));
        if (clean.size() > 20) {
            clean = new ArrayList<>(clean.subList(0, 20));
        }

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("totals", aggregates);
        payload.put("findings", clean);
        return payload;
    }

    static Map<String, Object> minimalDetails(Map<String, Object> details) {
        Map<String, Object> clean = new LinkedHashMap<>();
        if (details == null) {
            return clean;
        }
        for (Map.Entry<String, Double> allowed : NUMERIC_DETAILS.entrySet()) {
            Object value = details.get(allowed.getKey());
            if (value instanceof Number number && !(value instanceof Boolean)) {
                double asDouble = number.doubleValue();
                if (asDouble >= 0 && asDouble <= allowed.getValue()) {
                    clean.put(allowed.getKey(), value);
                }
            }
        }
        Object volumeType = details.get("volume_type");
        if (volumeType instanceof String text && VOLUME_TYPES.contains(text)) {
            clean.put("volume_type", text);
        }
        Object instanceType = details.get("instance_type");
        if (instanceType instanceof String text && text.matches(INSTANCE_TYPE)) {
            clean.put("instance_type", text);
        }
        return clean;
    }

    static BigDecimal monetaryValue(BigDecimal value) {
        if (value == null || value.signum() < 0) {
            throw new IllegalArgumentException("Savings must be finite nonnegative amounts in cents");
        }
        BigDecimal rounded = value.setScale(2, RoundingMode.HALF_UP);
        if (rounded.compareTo(value) != 0) {
            throw new IllegalArgumentException("Savings must be finite nonnegative amounts in cents");
        }
        return rounded;
    }
}
