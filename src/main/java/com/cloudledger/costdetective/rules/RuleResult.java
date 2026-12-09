package com.cloudledger.costdetective.rules;

import java.util.ArrayList;
import java.util.List;

/** Findings plus resource-level skips for one rule in one region. */
public class RuleResult {

    private final List<FindingCandidate> findings = new ArrayList<>();
    private final List<SkippedCheck> skippedChecks = new ArrayList<>();

    public void add(FindingCandidate finding) {
        findings.add(finding);
    }

    public void skip(String ruleId, String region, String resourceId, String reason, String detail) {
        skippedChecks.add(new SkippedCheck(ruleId, region, resourceId, reason, detail));
    }

    public List<FindingCandidate> findings() {
        return findings;
    }

    public List<SkippedCheck> skippedChecks() {
        return skippedChecks;
    }
}
