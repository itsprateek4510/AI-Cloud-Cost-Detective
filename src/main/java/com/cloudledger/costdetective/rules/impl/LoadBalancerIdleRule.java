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

import java.math.BigDecimal;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Component
public class LoadBalancerIdleRule implements Rule {

    public static final String RULE_ID = "load_balancer_idle";
    private static final Set<String> SUPPORTED = Set.of("application", "network", "classic");

    private final PricingService pricing;

    public LoadBalancerIdleRule(PricingService pricing) {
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

        for (var loadBalancer : context.elbv2().describeLoadBalancersPaginator().loadBalancers()) {
            String kind = loadBalancer.typeAsString() == null ? "application" : loadBalancer.typeAsString();
            String resourceId = loadBalancer.loadBalancerArn().split(":loadbalancer/")[1];
            if (loadBalancer.state() != null && !"active".equals(loadBalancer.state().codeAsString())) {
                continue;
            }
            evaluate(context, result, region, start, end, kind, resourceId, loadBalancer.createdTime(), kind);
        }
        for (var loadBalancer : context.elb().describeLoadBalancersPaginator().loadBalancerDescriptions()) {
            evaluate(context, result, region, start, end, "classic", loadBalancer.loadBalancerName(),
                    loadBalancer.createdTime(), "classic");
        }
        return result;
    }

    private void evaluate(AwsRegionContext context, RuleResult result, String region, Instant start, Instant end,
                          String kind, String resourceId, Instant createdTime, String pricingVariant) {
        if (!SUPPORTED.contains(kind)) {
            result.skip(RULE_ID, region, resourceId, SkippedCheck.UNSUPPORTED_RESOURCE,
                    "This load balancer type has no supported idle/pricing check.");
            return;
        }
        if (createdTime == null || createdTime.isAfter(start)) {
            result.skip(RULE_ID, region, resourceId, SkippedCheck.RESOURCE_TOO_NEW,
                    "Load balancer does not cover the full observation window.");
            return;
        }
        String namespace = switch (kind) {
            case "network" -> "AWS/NetworkELB";
            case "classic" -> "AWS/ELB";
            default -> "AWS/ApplicationELB";
        };
        String dimension = "classic".equals(kind) ? "LoadBalancerName" : "LoadBalancer";
        List<String> metrics = "network".equals(kind)
                ? List.of("NewFlowCount", "ProcessedBytes")
                : List.of("RequestCount");

        for (String metric : metrics) {
            var values = MetricsSupport.dailyMetric(context.cloudWatch(), namespace, metric, dimension,
                    resourceId, Statistic.SUM, start, end);
            if (values == null) {
                result.skip(RULE_ID, region, resourceId, SkippedCheck.INSUFFICIENT_METRICS,
                        "Complete daily request/flow metrics are required; missing data is not zero traffic.");
                return;
            }
            if (values.stream().anyMatch(value -> value > 0)) {
                return;
            }
        }
        var price = pricing.estimate(region, "load_balancer", pricingVariant, BigDecimal.ONE);
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("observation_days", MetricsSupport.OBSERVATION_DAYS);
        details.put("load_balancer_type", kind);
        details.put("pricing_note", price.note());
        details.put("savings_basis", "Base load balancer hours only; excludes capacity units and public IPv4.");
        result.add(new FindingCandidate(RULE_ID, resourceId, "load_balancer", region, FindingCandidate.MEDIUM,
                "Potentially idle load balancer",
                "No requests or flows were observed across a complete observation window. Verify DNS, failover and network dependencies before removing this load balancer.",
                price.amount(), details));
    }
}
