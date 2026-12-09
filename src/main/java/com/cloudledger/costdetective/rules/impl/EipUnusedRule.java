package com.cloudledger.costdetective.rules.impl;

import com.cloudledger.costdetective.aws.AwsRegionContext;
import com.cloudledger.costdetective.aws.PricingService;
import com.cloudledger.costdetective.rules.FindingCandidate;
import com.cloudledger.costdetective.rules.Rule;
import com.cloudledger.costdetective.rules.RuleResult;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.services.ec2.model.Address;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.Map;

@Component
public class EipUnusedRule implements Rule {

    private final PricingService pricing;

    public EipUnusedRule(PricingService pricing) {
        this.pricing = pricing;
    }

    @Override
    public String ruleId() {
        return "eip_unused";
    }

    @Override
    public RuleResult scan(AwsRegionContext context, String region) {
        RuleResult result = new RuleResult();
        for (Address address : context.ec2().describeAddresses().addresses()) {
            boolean associated = address.associationId() != null || address.instanceId() != null
                    || address.networkInterfaceId() != null;
            if (associated || address.allocationId() == null) {
                continue;
            }
            String pool = address.publicIpv4Pool() == null ? "amazon" : address.publicIpv4Pool();
            boolean amazonOwned = "amazon".equals(pool) && address.customerOwnedIp() == null;
            var price = pricing.estimate(region, "eip", null, BigDecimal.ONE);
            Map<String, Object> details = new LinkedHashMap<>();
            details.put("pricing_note", amazonOwned ? price.note()
                    : "Unknown charge for a customer-owned IPv4 pool; no savings claimed.");
            result.add(new FindingCandidate(ruleId(), address.allocationId(), "eip", region,
                    FindingCandidate.MEDIUM, "Unassociated Elastic IP",
                    "This allocated public IPv4 address is not associated. Release it only after checking dependencies.",
                    amazonOwned ? price.amount() : BigDecimal.ZERO.setScale(2), details));
        }
        return result;
    }
}
