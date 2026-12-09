package com.cloudledger.costdetective.rules.impl;

import com.cloudledger.costdetective.aws.AwsRegionContext;
import com.cloudledger.costdetective.aws.MetricsSupport;
import com.cloudledger.costdetective.aws.PricingService;
import com.cloudledger.costdetective.rules.FindingCandidate;
import com.cloudledger.costdetective.rules.Rule;
import com.cloudledger.costdetective.rules.RuleResult;
import com.cloudledger.costdetective.rules.SkippedCheck;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.services.cloudwatch.model.Statistic;
import software.amazon.awssdk.services.ec2.model.NatGateway;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Component
public class NatIdleRule implements Rule {

    public static final String RULE_ID = "nat_idle";

    private final PricingService pricing;

    public NatIdleRule(PricingService pricing) {
        this.pricing = pricing;
    }

    @Override
    public String ruleId() {
        return RULE_ID;
    }

    @Override
    public RuleResult scan(AwsRegionContext context, String region) {
        RuleResult result = new RuleResult();
        Instant[] window = MetricsSupport.observationWindow();
        Instant start = window[0];
        Instant end = window[1];

        for (NatGateway gateway : context.ec2().describeNatGatewaysPaginator().natGateways()) {
            if (!"available".equals(gateway.stateAsString())) {
                continue;
            }
            String resourceId = gateway.natGatewayId();
            if (gateway.createTime() == null || gateway.createTime().isAfter(start)) {
                result.skip(RULE_ID, region, resourceId, SkippedCheck.RESOURCE_TOO_NEW,
                        "Gateway age does not cover the full 14-day observation window.");
                continue;
            }
            List<Double> inbound = MetricsSupport.dailyMetric(context.cloudWatch(), "AWS/NATGateway",
                    "BytesInFromSource", "NatGatewayId", resourceId, Statistic.SUM, start, end);
            List<Double> outbound = MetricsSupport.dailyMetric(context.cloudWatch(), "AWS/NATGateway",
                    "BytesInFromDestination", "NatGatewayId", resourceId, Statistic.SUM, start, end);
            if (inbound == null || outbound == null) {
                result.skip(RULE_ID, region, resourceId, SkippedCheck.INSUFFICIENT_METRICS,
                        "Both traffic directions need at least 288 samples per metric per day for all 14 days.");
                continue;
            }
            List<Double> dailyTraffic = new ArrayList<>();
            for (int i = 0; i < Math.min(inbound.size(), outbound.size()); i++) {
                dailyTraffic.add(inbound.get(i) + outbound.get(i));
            }
            double maxTraffic = MetricsSupport.max(dailyTraffic);
            if (maxTraffic > MetricsSupport.DAILY_TRAFFIC_LIMIT) {
                continue;
            }
            var price = pricing.estimate(region, "nat", null, BigDecimal.ONE);
            Map<String, Object> details = new LinkedHashMap<>();
            details.put("observation_days", MetricsSupport.OBSERVATION_DAYS);
            details.put("network_max_daily_bytes", maxTraffic);
            details.put("window_start", start.toString());
            details.put("window_end", end.toString());
            details.put("pricing_note", price.note());
            details.put("savings_basis",
                    "Gateway hourly charge only; excludes data processing and public IPv4 charges.");
            result.add(new FindingCandidate(RULE_ID, resourceId, "nat", region, FindingCandidate.MEDIUM,
                    "Potentially idle NAT Gateway",
                    "Combined inbound traffic stayed at or below 1 MiB per day for 14 full days. Verify private-subnet egress dependencies before removing.",
                    price.amount(), details));
        }
        return result;
    }
}
