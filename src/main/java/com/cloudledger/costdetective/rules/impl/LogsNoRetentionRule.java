package com.cloudledger.costdetective.rules.impl;

import com.cloudledger.costdetective.aws.AwsRegionContext;
import com.cloudledger.costdetective.aws.PricingService;
import com.cloudledger.costdetective.rules.FindingCandidate;
import com.cloudledger.costdetective.rules.Rule;
import com.cloudledger.costdetective.rules.RuleResult;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.Map;

@Component
public class LogsNoRetentionRule implements Rule {

    private final PricingService pricing;

    public LogsNoRetentionRule(PricingService pricing) {
        this.pricing = pricing;
    }

    @Override
    public String ruleId() {
        return "logs_no_retention";
    }

    @Override
    public RuleResult scan(AwsRegionContext context, String region) {
        RuleResult result = new RuleResult();
        for (var group : context.logs().describeLogGroupsPaginator().logGroups()) {
            if (group.retentionInDays() != null && group.retentionInDays() > 0) {
                continue;
            }
            long storedBytes = group.storedBytes() == null ? 0L : group.storedBytes();
            BigDecimal gib = BigDecimal.valueOf(storedBytes)
                    .divide(BigDecimal.valueOf(1024L * 1024L * 1024L), 6, java.math.RoundingMode.HALF_UP);
            var storage = pricing.estimate(region, "logs", null, gib);

            Map<String, Object> details = new LinkedHashMap<>();
            details.put("stored_bytes", storedBytes);
            details.put("estimated_storage_monthly_usd", storage.amount().toPlainString());
            details.put("pricing_note", storage.note());
            details.put("savings_note",
                    "Retention savings cannot be calculated without log age distribution and a target retention period.");
            result.add(new FindingCandidate(ruleId(), group.logGroupName(), "logs", region,
                    FindingCandidate.LOW, "CloudWatch log group has no retention",
                    "Logs are retained indefinitely. Choose a retention policy that meets operational and compliance needs.",
                    BigDecimal.ZERO.setScale(2), details));
        }
        return result;
    }
}
