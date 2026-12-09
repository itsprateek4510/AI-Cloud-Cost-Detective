package com.cloudledger.costdetective.rules.impl;

import com.cloudledger.costdetective.aws.AwsRegionContext;
import com.cloudledger.costdetective.aws.MetricsSupport;
import com.cloudledger.costdetective.aws.PricingService;
import com.cloudledger.costdetective.rules.FindingCandidate;
import com.cloudledger.costdetective.rules.Rule;
import com.cloudledger.costdetective.rules.RuleResult;
import com.cloudledger.costdetective.rules.SkippedCheck;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.services.ec2.model.Instance;
import software.amazon.awssdk.services.ec2.model.InstanceStateName;
import software.amazon.awssdk.services.cloudwatch.model.Statistic;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Component
public class Ec2IdleRule implements Rule {

    public static final String RULE_ID = "ec2_idle";

    private final PricingService pricing;

    public Ec2IdleRule(PricingService pricing) {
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

        var paginator = context.ec2().describeInstancesPaginator(request -> request
                .filters(filter -> filter.name("instance-state-name").values("running")));
        for (var reservation : paginator.reservations()) {
            for (Instance instance : reservation.instances()) {
                if (instance.state() == null || instance.state().name() != InstanceStateName.RUNNING) {
                    continue;
                }
                String resourceId = instance.instanceId();
                if (instance.launchTime() == null || instance.launchTime().isAfter(start)) {
                    result.skip(RULE_ID, region, resourceId, SkippedCheck.RESOURCE_TOO_NEW,
                            "The current instance run does not cover the full 14-day observation window.");
                    continue;
                }
                List<Double> cpu = MetricsSupport.dailyMetric(context.cloudWatch(), "AWS/EC2", "CPUUtilization",
                        "InstanceId", resourceId, Statistic.MAXIMUM, start, end);
                List<Double> incoming = MetricsSupport.dailyMetric(context.cloudWatch(), "AWS/EC2", "NetworkIn",
                        "InstanceId", resourceId, Statistic.SUM, start, end);
                List<Double> outgoing = MetricsSupport.dailyMetric(context.cloudWatch(), "AWS/EC2", "NetworkOut",
                        "InstanceId", resourceId, Statistic.SUM, start, end);
                if (cpu == null || incoming == null || outgoing == null) {
                    result.skip(RULE_ID, region, resourceId, SkippedCheck.INSUFFICIENT_METRICS,
                            "CPU maximum and network sums need at least 288 samples per metric per day for all 14 days.");
                    continue;
                }
                List<Double> dailyTraffic = new ArrayList<>();
                for (int i = 0; i < Math.min(incoming.size(), outgoing.size()); i++) {
                    dailyTraffic.add(incoming.get(i) + outgoing.get(i));
                }
                double maxCpu = MetricsSupport.max(cpu);
                double maxTraffic = MetricsSupport.max(dailyTraffic);
                if (maxCpu > 1 || maxTraffic > MetricsSupport.DAILY_TRAFFIC_LIMIT) {
                    continue;
                }
                var price = pricing.estimate(region, "ec2", instance.instanceTypeAsString(), BigDecimal.ONE);
                boolean supportedBilling = "Linux/UNIX".equals(defaulted(instance.platformDetails(), "Linux/UNIX"))
                        && instance.platform() == null
                        && "default".equals(defaulted(instance.placement() == null ? null
                                : instance.placement().tenancyAsString(), "default"))
                        && instance.instanceLifecycle() == null;

                Map<String, Object> details = new LinkedHashMap<>();
                details.put("instance_type", instance.instanceTypeAsString());
                details.put("observation_days", MetricsSupport.OBSERVATION_DAYS);
                details.put("window_start", start.toString());
                details.put("window_end", end.toString());
                details.put("cpu_max_percent", maxCpu);
                details.put("network_max_daily_bytes", maxTraffic);
                details.put("pricing_note", supportedBilling ? price.note()
                        : "Unknown price for this platform, tenancy or lifecycle; no savings claimed.");
                result.add(new FindingCandidate(RULE_ID, resourceId, "ec2", region, FindingCandidate.MEDIUM,
                        "Potentially idle EC2 instance",
                        "CPU stayed at or below 1% and combined network traffic at or below 1 MiB per day for 14 full days. Review workload before stopping.",
                        supportedBilling ? price.amount() : BigDecimal.ZERO.setScale(2), details));
            }
        }
        return result;
    }

    private static String defaulted(String value, String fallback) {
        return value == null ? fallback : value;
    }
}
