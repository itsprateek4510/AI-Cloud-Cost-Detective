package com.cloudledger.costdetective.rules;

import java.util.Map;

/**
 * A check that could not run. Skips are surfaced to the user so an incomplete
 * scan is never presented as a healthy account.
 */
public record SkippedCheck(
        String ruleId,
        String region,
        String resourceId,
        String reason,
        String detail) {

    public static final String ACCESS_DENIED = "access_denied";
    public static final String AWS_ERROR = "aws_error";
    public static final String INSUFFICIENT_METRICS = "insufficient_metrics";
    public static final String RESOURCE_TOO_NEW = "resource_too_new";
    public static final String UNSUPPORTED_RESOURCE = "unsupported_resource";

    public Map<String, Object> toMap() {
        Map<String, Object> value = new java.util.LinkedHashMap<>();
        value.put("rule_id", ruleId);
        value.put("region", region);
        if (resourceId != null) {
            value.put("resource_id", resourceId);
        }
        value.put("reason", reason);
        value.put("detail", detail);
        return value;
    }
}
