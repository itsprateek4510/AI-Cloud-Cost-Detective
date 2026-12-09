package com.cloudledger.costdetective.rules;

import com.cloudledger.costdetective.aws.AwsRegionContext;
import com.cloudledger.costdetective.aws.AwsSessionService;
import com.cloudledger.costdetective.config.AppProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import software.amazon.awssdk.auth.credentials.AwsCredentials;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.BiConsumer;

/**
 * Runs every rule in every enabled region. Regions are independent, so they are
 * scanned concurrently; a failing or denied rule becomes a skipped check rather
 * than losing the rest of the scan.
 */
@Slf4j
@Service
public class RuleScanner {

    private static final List<String> RULE_ORDER = List.of(
            "ebs_unattached", "eip_unused", "ec2_idle", "nat_idle",
            "logs_no_retention", "load_balancer_idle", "snapshots_old", "rds_dev");

    private final AwsSessionService sessionService;
    private final AppProperties properties;
    private final List<Rule> rules;

    public RuleScanner(AwsSessionService sessionService, AppProperties properties, List<Rule> rules) {
        this.sessionService = sessionService;
        this.properties = properties;
        this.rules = rules.stream()
                .sorted(Comparator.comparingInt(rule -> {
                    int index = RULE_ORDER.indexOf(rule.ruleId());
                    return index < 0 ? Integer.MAX_VALUE : index;
                }))
                .toList();
    }

    public ScanOutcome scan(AwsCredentials credentials, List<String> regions,
                            BiConsumer<Integer, Integer> onRegionComplete) {
        if (regions.isEmpty()) {
            return new ScanOutcome(List.of(), List.of());
        }
        int threads = Math.max(1, Math.min(properties.getScan().getRegionThreads(), regions.size()));
        ExecutorService executor = Executors.newFixedThreadPool(threads, runnable -> {
            Thread thread = new Thread(runnable);
            thread.setName("scan-region-" + thread.threadId());
            thread.setDaemon(true);
            return thread;
        });
        List<FoundingRegion> results = new ArrayList<>();
        try {
            List<Future<FoundingRegion>> futures = regions.stream()
                    .map(region -> executor.submit(() -> scanRegion(credentials, region)))
                    .toList();
            for (int completed = 0; completed < futures.size(); completed++) {
                FoundingRegion regionResult;
                try {
                    regionResult = futures.get(completed).get();
                } catch (Exception ex) {
                    log.warn("Region scan task failed", ex);
                    regionResult = new FoundingRegion(List.of(),
                            List.of(new SkippedCheck("aws_session", "global", null,
                                    SkippedCheck.AWS_ERROR, "AWS could not complete this check.")));
                }
                results.add(regionResult);
                if (onRegionComplete != null) {
                    onRegionComplete.accept(completed + 1, futures.size());
                }
            }
        } finally {
            executor.shutdownNow();
        }

        List<FindingCandidate> findings = results.stream().flatMap(r -> r.findings().stream())
                .sorted(Comparator
                        .comparing(FindingCandidate::savingsMonthly).reversed()
                        .thenComparing(FindingCandidate::region)
                        .thenComparing(FindingCandidate::ruleId)
                        .thenComparing(FindingCandidate::resourceId))
                .toList();
        List<SkippedCheck> skipped = results.stream().flatMap(r -> r.skippedChecks().stream())
                .sorted(Comparator.comparing(SkippedCheck::region)
                        .thenComparing(SkippedCheck::ruleId)
                        .thenComparing(skip -> skip.resourceId() == null ? "" : skip.resourceId()))
                .toList();
        return new ScanOutcome(findings, skipped);
    }

    private FoundingRegion scanRegion(AwsCredentials credentials, String region) {
        List<FindingCandidate> findings = new ArrayList<>();
        List<SkippedCheck> skippedChecks = new ArrayList<>();
        try (AwsRegionContext context = new AwsRegionContext(credentials, region,
                sessionService.overrideConfiguration())) {
            for (Rule rule : rules) {
                try {
                    RuleResult result = rule.scan(context, region);
                    findings.addAll(result.findings());
                    skippedChecks.addAll(result.skippedChecks());
                } catch (Exception ex) {
                    log.warn("Rule {} failed in {}", rule.ruleId(), region, ex);
                    skippedChecks.add(AwsErrors.toSkip(rule.ruleId(), region, null, ex));
                }
            }
        }
        return new FoundingRegion(findings, skippedChecks);
    }

    private record FoundingRegion(List<FindingCandidate> findings, List<SkippedCheck> skippedChecks) {
    }

    public record ScanOutcome(List<FindingCandidate> findings, List<SkippedCheck> skippedChecks) {
        public BigDecimal savingsMonthly() {
            return findings.stream()
                    .map(FindingCandidate::savingsMonthly)
                    .reduce(BigDecimal.ZERO.setScale(2), BigDecimal::add);
        }
    }
}
