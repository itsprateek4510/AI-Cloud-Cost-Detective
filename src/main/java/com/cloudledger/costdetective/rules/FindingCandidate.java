package com.cloudledger.costdetective.rules;

import java.math.BigDecimal;
import java.util.Map;

/** A deterministic scanner result before it is persisted. */
public record FindingCandidate(
        String ruleId,
        String resourceId,
        String resourceType,
        String region,
        String severity,
        String title,
        String description,
        BigDecimal savingsMonthly,
        Map<String, Object> details) {

    public static final String HIGH = "high";
    public static final String MEDIUM = "medium";
    public static final String LOW = "low";
}
