package com.cloudledger.costdetective.rules.impl;

import com.cloudledger.costdetective.aws.AwsRegionContext;
import com.cloudledger.costdetective.rules.FindingCandidate;
import com.cloudledger.costdetective.rules.Rule;
import com.cloudledger.costdetective.rules.RuleResult;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.services.rds.model.DBInstance;
import software.amazon.awssdk.services.rds.model.Tag;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

@Component
public class DevRdsRule implements Rule {

    public static final String RULE_ID = "rds_dev";
    private static final Set<String> DEV_ENVIRONMENTS =
            Set.of("dev", "development", "test", "testing", "stage", "staging", "sandbox");

    @Override
    public String ruleId() {
        return RULE_ID;
    }

    @Override
    public RuleResult scan(AwsRegionContext context, String region) {
        RuleResult result = new RuleResult();
        for (DBInstance instance : context.rds().describeDBInstancesPaginator().dbInstances()) {
            if (!"available".equals(instance.dbInstanceStatus())) {
                continue;
            }
            List<Tag> tags = instance.tagList() == null || instance.tagList().isEmpty()
                    ? context.rds().listTagsForResource(request -> request.resourceName(instance.dbInstanceArn())).tagList()
                    : instance.tagList();
            List<String> environments = tags.stream()
                    .filter(tag -> tag.key() != null
                            && Set.of("environment", "env").contains(tag.key().toLowerCase(Locale.ROOT)))
                    .map(tag -> tag.value() == null ? "" : tag.value().trim().toLowerCase(Locale.ROOT))
                    .toList();
            if (environments.isEmpty() || environments.stream().anyMatch(value -> !DEV_ENVIRONMENTS.contains(value))) {
                continue;
            }
            Map<String, Object> details = new LinkedHashMap<>();
            details.put("savings_note",
                    "Savings require an approved off-hours schedule and applicable engine pricing; no full-time deletion savings are assumed.");
            result.add(new FindingCandidate(RULE_ID, instance.dbInstanceIdentifier(), "rds", region,
                    FindingCandidate.LOW, "Development RDS scheduling review",
                    "An explicit environment tag identifies this database as non-production. Review a workload-aware off-hours schedule; do not stop production dependencies or assume every engine supports stopping.",
                    BigDecimal.ZERO.setScale(2), details));
        }
        return result;
    }
}
