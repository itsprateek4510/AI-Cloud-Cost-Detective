package com.cloudledger.costdetective.rules.impl;

import com.cloudledger.costdetective.aws.AwsRegionContext;
import com.cloudledger.costdetective.rules.FindingCandidate;
import com.cloudledger.costdetective.rules.Rule;
import com.cloudledger.costdetective.rules.RuleResult;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.services.ec2.model.Snapshot;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.Map;

@Component
public class OldSnapshotRule implements Rule {

    private final java.time.Clock clock = java.time.Clock.systemUTC();

    @Override
    public String ruleId() {
        return "snapshots_old";
    }

    @Override
    public RuleResult scan(AwsRegionContext context, String region) {
        RuleResult result = new RuleResult();
        Instant now = clock.instant();
        Instant cutoff = now.minus(90, ChronoUnit.DAYS);

        for (Snapshot snapshot : context.ec2().describeSnapshotsPaginator(request -> request.ownerIds("self")).snapshots()) {
            if (!"completed".equals(snapshot.stateAsString()) || snapshot.startTime() == null
                    || snapshot.startTime().isAfter(cutoff)) {
                continue;
            }
            Map<String, Object> details = new LinkedHashMap<>();
            details.put("age_days", ChronoUnit.DAYS.between(snapshot.startTime(), now));
            details.put("savings_note",
                    "Snapshots are incremental; source volume size does not reveal billed snapshot bytes or deletion savings.");
            result.add(new FindingCandidate(ruleId(), snapshot.snapshotId(), "snapshot", region,
                    FindingCandidate.LOW, "Old snapshot review candidate",
                    "Snapshot is at least ninety days old. Age alone is not waste: verify backup retention, AMI references and recovery dependencies before removal.",
                    BigDecimal.ZERO.setScale(2), details));
        }
        return result;
    }
}
