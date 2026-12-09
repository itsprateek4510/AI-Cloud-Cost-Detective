package com.cloudledger.costdetective.rules.impl;

import com.cloudledger.costdetective.aws.AwsRegionContext;
import com.cloudledger.costdetective.aws.PricingService;
import com.cloudledger.costdetective.rules.FindingCandidate;
import com.cloudledger.costdetective.rules.Rule;
import com.cloudledger.costdetective.rules.RuleResult;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.services.ec2.model.Volume;

import java.util.LinkedHashMap;
import java.util.Map;

@Component
public class EbsUnattachedRule implements Rule {

    private final PricingService pricing;

    public EbsUnattachedRule(PricingService pricing) {
        this.pricing = pricing;
    }

    @Override
    public String ruleId() {
        return "ebs_unattached";
    }

    @Override
    public RuleResult scan(AwsRegionContext context, String region) {
        RuleResult result = new RuleResult();
        for (Volume volume : context.ec2().describeVolumesPaginator().volumes()) {
            if (!"available".equals(volume.stateAsString()) || !volume.attachments().isEmpty()) {
                continue;
            }
            var price = pricing.estimate(region, "ebs", volume.volumeTypeAsString(),
                    java.math.BigDecimal.valueOf(volume.size()));
            Map<String, Object> details = new LinkedHashMap<>();
            details.put("size_gib", volume.size());
            details.put("volume_type", volume.volumeTypeAsString());
            details.put("pricing_note", price.note());
            result.add(new FindingCandidate(ruleId(), volume.volumeId(), "ebs", region,
                    FindingCandidate.MEDIUM, "Unattached EBS volume",
                    "This available volume is not attached. Review ownership and snapshot requirements before deletion.",
                    price.amount(), details));
        }
        return result;
    }
}
