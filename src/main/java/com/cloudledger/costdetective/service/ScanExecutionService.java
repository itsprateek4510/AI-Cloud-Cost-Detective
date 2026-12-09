package com.cloudledger.costdetective.service;

import com.cloudledger.costdetective.aws.AwsSessionService;
import com.cloudledger.costdetective.config.AppProperties;
import com.cloudledger.costdetective.model.AccountAutomation;
import com.cloudledger.costdetective.model.AwsAccount;
import com.cloudledger.costdetective.model.Finding;
import com.cloudledger.costdetective.model.Scan;
import com.cloudledger.costdetective.model.ScheduledRun;
import com.cloudledger.costdetective.model.User;
import com.cloudledger.costdetective.repository.AccountAutomationRepository;
import com.cloudledger.costdetective.repository.AwsAccountRepository;
import com.cloudledger.costdetective.repository.FindingRepository;
import com.cloudledger.costdetective.repository.ScanRepository;
import com.cloudledger.costdetective.repository.ScheduledRunRepository;
import com.cloudledger.costdetective.repository.UserRepository;
import com.cloudledger.costdetective.rules.FindingCandidate;
import com.cloudledger.costdetective.rules.RuleScanner;
import com.cloudledger.costdetective.rules.SkippedCheck;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import software.amazon.awssdk.auth.credentials.AwsCredentials;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;

/**
 * Claims queued scans atomically and executes them outside any long-running
 * transaction. Progress writes use short transactions so the API stays readable.
 */
@Slf4j
@Service
public class ScanExecutionService {

    private static final Set<String> FATAL_SKIPS = Set.of("region_discovery", "aws_session");

    private final ScanRepository scans;
    private final FindingRepository findings;
    private final AwsAccountRepository accounts;
    private final ScheduledRunRepository scheduledRuns;
    private final AccountAutomationRepository automations;
    private final UserRepository users;
    private final AwsSessionService aws;
    private final RuleScanner scanner;
    private final AppProperties properties;
    private final TransactionTemplate transactionTemplate;

    public ScanExecutionService(ScanRepository scans, FindingRepository findings, AwsAccountRepository accounts,
                                ScheduledRunRepository scheduledRuns, AccountAutomationRepository automations,
                                UserRepository users, AwsSessionService aws, RuleScanner scanner,
                                AppProperties properties, PlatformTransactionManager transactionManager) {
        this.scans = scans;
        this.findings = findings;
        this.accounts = accounts;
        this.scheduledRuns = scheduledRuns;
        this.automations = automations;
        this.users = users;
        this.aws = aws;
        this.scanner = scanner;
        this.properties = properties;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    public Long claimNext() {
        return transactionTemplate.execute(status -> {
            Long scanId = scans.lockNextPendingId();
            if (scanId == null) {
                return null;
            }
            int claimed = scans.claim(scanId, now());
            return claimed == 1 ? scanId : null;
        });
    }

    public void execute(Long scanId) {
        Scan scan = scans.findById(scanId).orElse(null);
        if (scan == null || !Scan.RUNNING.equals(scan.getStatus())) {
            return;
        }
        AwsAccount account = accounts.findById(scan.getAccountId()).orElse(null);
        if (account == null || !account.isVerified()) {
            fail(scanId, "Account is no longer verified", null);
            return;
        }

        ScheduledRun scheduledRun = scheduledRuns.findByScanId(scanId).orElse(null);
        if (scheduledRun != null && !scheduledRunStillValid(scheduledRun, account)) {
            // A scheduled run must not execute against access or preferences that
            // changed after it was enqueued. This mirrors the Python claim step.
            failScheduledRun(scanId, scheduledRun);
            return;
        }

        AwsCredentials credentials;
        List<String> regions;
        try {
            credentials = aws.assumeRole(account.getRoleArn(), account.getExternalId());
            regions = aws.enabledRegions(credentials);
        } catch (RuntimeException ex) {
            log.warn("Scan {} could not initialize AWS access: {}", scanId, ex.getClass().getSimpleName());
            fail(scanId, "Unable to initialize AWS scanning. Review skipped checks and role permissions.",
                    new SkippedCheck("region_discovery", "global", null, SkippedCheck.AWS_ERROR,
                            "AWS could not complete this check."));
            return;
        }

        try {
            RuleScanner.ScanOutcome outcome = scanner.scan(credentials, regions, (completed, total) -> {
                int progress = 5 + (85 * completed / total);
                transactionTemplate.executeWithoutResult(status -> scans.updateProgress(scanId, progress));
            });
            persist(scanId, outcome);
        } catch (RuntimeException ex) {
            log.error("Scan {} failed", scanId, ex);
            fail(scanId, "Scan failed. Start a new scan or contact the operator.", null);
        }
    }

    private void persist(Long scanId, RuleScanner.ScanOutcome outcome) {
        transactionTemplate.executeWithoutResult(status -> {
            Scan scan = scans.lockById(scanId).orElse(null);
            if (scan == null || !Scan.RUNNING.equals(scan.getStatus())) {
                // A cancelled or recovered job must not overwrite a terminal state.
                return;
            }
            scan.setSkippedChecks(outcome.skippedChecks().stream().map(SkippedCheck::toMap).toList());
            boolean fatal = outcome.skippedChecks().stream()
                    .anyMatch(skip -> FATAL_SKIPS.contains(skip.ruleId()));
            if (fatal) {
                scan.setStatus(Scan.FAILED);
                scan.setErrorMessage("Unable to initialize AWS scanning. Review skipped checks and role permissions.");
            } else {
                findings.deleteByScanId(scanId);
                List<Finding> rows = outcome.findings().stream()
                        .map(candidate -> toEntity(scanId, candidate))
                        .toList();
                findings.saveAll(rows);
                scan.setSavingsMonthly(outcome.savingsMonthly());
                scan.setStatus(Scan.COMPLETED);
                scan.setProgress(100);
            }
            scan.setCompletedAt(now());
            finishScheduledRun(scan);
        });
    }

    private void fail(Long scanId, String message, SkippedCheck skip) {
        transactionTemplate.executeWithoutResult(status -> {
            Scan scan = scans.lockById(scanId).orElse(null);
            if (scan == null || Scan.COMPLETED.equals(scan.getStatus())) {
                return;
            }
            if (skip != null) {
                scan.setSkippedChecks(List.of(skip.toMap()));
            }
            scan.setStatus(Scan.FAILED);
            scan.setErrorMessage(message);
            scan.setCompletedAt(now());
            finishScheduledRun(scan);
        });
    }

    private boolean scheduledRunStillValid(ScheduledRun run, AwsAccount account) {
        AccountAutomation config = automations.findById(run.getAccountId()).orElse(null);
        User owner = users.findById(account.getUserId()).orElse(null);
        if (owner == null || config == null || !Boolean.TRUE.equals(config.getEnabled())
                || !java.util.Objects.equals(config.getRevision(), run.getConfigurationRevision())
                || !java.util.Objects.equals(account.getRoleArn(), run.getRoleArn())) {
            return false;
        }
        var allowed = properties.pilotAllowedEmails();
        return allowed.isEmpty() || allowed.contains(owner.getEmail().toLowerCase(java.util.Locale.ROOT));
    }

    private void failScheduledRun(Long scanId, ScheduledRun run) {
        transactionTemplate.executeWithoutResult(status -> {
            Scan scan = scans.lockById(scanId).orElse(null);
            ScheduledRun current = scheduledRuns.findById(run.getId()).orElse(null);
            String message = "Account access or automation preferences changed before dispatch.";
            if (current != null) {
                current.setStatus(ScheduledRun.SKIPPED);
                current.setErrorMessage(message);
                current.setCompletedAt(now());
                if (ScheduledRun.DELIVERY_PENDING.equals(current.getDeliveryStatus())) {
                    current.setDeliveryStatus(ScheduledRun.DELIVERY_SKIPPED);
                }
            }
            if (scan != null && !Scan.COMPLETED.equals(scan.getStatus())) {
                scan.setStatus(Scan.FAILED);
                scan.setErrorMessage(message);
                scan.setCompletedAt(now());
            }
        });
    }

    private void finishScheduledRun(Scan scan) {
        scheduledRuns.findByScanId(scan.getId()).ifPresent(run -> {
            run.setStatus(Scan.COMPLETED.equals(scan.getStatus())
                    ? ScheduledRun.COMPLETED : ScheduledRun.FAILED);
            run.setErrorMessage(Scan.COMPLETED.equals(scan.getStatus()) ? null
                    : "Scheduled scan failed. Open the scan for details.");
            run.setCompletedAt(now());
        });
    }

    private static Finding toEntity(Long scanId, FindingCandidate candidate) {
        Finding finding = new Finding();
        finding.setScanId(scanId);
        finding.setRuleId(candidate.ruleId());
        finding.setResourceId(candidate.resourceId());
        finding.setResourceType(candidate.resourceType());
        finding.setRegion(candidate.region());
        finding.setSeverity(candidate.severity());
        finding.setTitle(candidate.title());
        finding.setDescription(candidate.description());
        finding.setSavingsMonthly(candidate.savingsMonthly());
        finding.setDetails(candidate.details());
        return finding;
    }

    private static OffsetDateTime now() {
        return OffsetDateTime.now(ZoneOffset.UTC);
    }
}
