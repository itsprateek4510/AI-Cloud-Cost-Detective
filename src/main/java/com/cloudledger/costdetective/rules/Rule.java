package com.cloudledger.costdetective.rules;

import com.cloudledger.costdetective.aws.AwsRegionContext;

public interface Rule {

    String ruleId();

    RuleResult scan(AwsRegionContext context, String region);
}
