package com.cloudledger.costdetective.service;

import com.cloudledger.costdetective.config.AppProperties;
import com.cloudledger.costdetective.model.*;
import com.cloudledger.costdetective.repository.*;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Composes and delivers scheduled reports. No database lock is held during SMTP
 * I/O and exactly one send is attempted: retrying an ambiguous transport failure
 * could deliver the same message twice.
 */
@Slf4j
@Service
public class DeliveryService {

    private final ScheduledRunRepository runs;
    private final ScanRepository scans;
    private final FindingRepository findings;
    private final AwsAccountRepository accounts;
    private final UserRepository users;
    private final AccountAutomationRepository automations;
    private final CostService costService;
    private final ReportSender sender;
    private final AppProperties properties;
    private final TransactionTemplate transactionTemplate;

    public DeliveryService(ScheduledRunRepository runs, ScanRepository scans, FindingRepository findings,
                           AwsAccountRepository accounts, UserRepository users,
                           AccountAutomationRepository automations, CostService costService,
                           ReportSender sender, AppProperties properties,
                           PlatformTransactionManager transactionManager) {
        this.runs = runs;
        this.scans = scans;
        this.findings = findings;
        this.accounts = accounts;
        this.users = users;
        this.automations = automations;
        this.costService = costService;
        this.sender = sender;
        this.properties = properties;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    public int dispatchPending() {
        int sent = 0;
        for (ScheduledRun run : runs.findByStatusInAndDeliveryStatus(
                List.of(ScheduledRun.COMPLETED, ScheduledRun.FAILED), ScheduledRun.DELIVERY_PENDING)) {
            try {
                if (deliver(run.getId())) {
                    sent++;
                }
            } catch (RuntimeException ex) {
                log.error("Scheduled delivery {} failed", run.getId(), ex);
            }
        }
        return sent;
    }

    /** @return true when a message was handed to SMTP successfully. */
    public boolean deliver(Long runId) {
        Draft draft = transactionTemplate.execute(status -> compose(runId));
        if (draft == null) {
            return false;
        }
        String deliveryStatus;
        String error = null;
        try {
            sender.send("email", draft.recipient(), "Your scheduled CloudLedger review", draft.text());
            deliveryStatus = ScheduledRun.DELIVERY_SENT;
        } catch (RuntimeException ex) {
            log.error("Scheduled email {} failed ({})", runId, ex.getClass().getSimpleName());
            deliveryStatus = ScheduledRun.DELIVERY_FAILED;
            error = "Email could not be confirmed. Check operator SMTP configuration. "
                    + "No automatic retry was attempted.";
        }
        final String status = deliveryStatus;
        final String failure = error;
        transactionTemplate.executeWithoutResult(tx -> runs.findById(runId).ifPresent(run -> {
            run.setDeliveryStatus(status);
            if (failure != null) {
                run.setErrorMessage(failure);
            }
        }));
        return ScheduledRun.DELIVERY_SENT.equals(deliveryStatus);
    }

    private Draft compose(Long runId) {
        ScheduledRun run = runs.findById(runId).orElse(null);
        if (run == null || !ScheduledRun.DELIVERY_PENDING.equals(run.getDeliveryStatus())
                || !(ScheduledRun.COMPLETED.equals(run.getStatus()) || ScheduledRun.FAILED.equals(run.getStatus()))) {
            return null;
        }
        AwsAccount account = accounts.findById(run.getAccountId()).orElse(null);
        AccountAutomation config = automations.findById(run.getAccountId()).orElse(null);
        User owner = account == null ? null : users.findById(account.getUserId()).orElse(null);
        boolean eligible = account != null && owner != null && account.isVerified()
                && config != null && Boolean.TRUE.equals(config.getEnabled())
                && Boolean.TRUE.equals(config.getEmailReports())
                && java.util.Objects.equals(account.getRoleArn(), run.getRoleArn())
                && properties.smtpConfigured() && !"dev:local".equals(owner.getGoogleSub())
                && (properties.pilotAllowedEmails().isEmpty()
                    || properties.pilotAllowedEmails().contains(owner.getEmail().toLowerCase(java.util.Locale.ROOT)));
        if (!eligible) {
            run.setDeliveryStatus(ScheduledRun.DELIVERY_SKIPPED);
            return null;
        }
        Scan scan = run.getScanId() == null ? null : scans.findById(run.getScanId()).orElse(null);
        if (scan == null) {
            run.setDeliveryStatus(ScheduledRun.DELIVERY_SKIPPED);
            return null;
        }
        List<Finding> rows = findings.findByScanIdOrderBySavingsMonthlyDescIdAsc(scan.getId());
        BigDecimal total = rows.stream().map(Finding::getSavingsMonthly)
                .reduce(BigDecimal.ZERO.setScale(2), BigDecimal::add);

        List<String> lines = new ArrayList<>();
        lines.add("CloudLedger scheduled review");
        lines.add("Connection #" + account.getId() + " | scan #" + scan.getId() + " | " + scan.getStatus());
        lines.add("Findings: " + rows.size() + " | skipped checks: "
                + (scan.getSkippedChecks() == null ? 0 : scan.getSkippedChecks().size()));
        lines.add("Estimated monthly opportunity: USD " + total.setScale(2, java.math.RoundingMode.HALF_UP));
        rows.stream().limit(5).forEach(finding -> lines.add("- " + finding.getTitle() + " | "
                + finding.getRegion() + " | USD "
                + finding.getSavingsMonthly().setScale(2, java.math.RoundingMode.HALF_UP) + "/month"));
        if (Scan.COMPLETED.equals(scan.getStatus())) {
            try {
                Map<String, Object> costs = costService.getCostData(account.getId());
                var review = CostAnalyzer.analyze(costs, config.getBudgetMonthly(), config.getBudgetCurrency(),
                        config.getChangePercent(), config.getMinimumChange());
                if (review.available()) {
                    lines.add("Latest completed month (" + review.latestMonth() + "): " + review.currency()
                            + " " + review.latestTotal().setScale(2, java.math.RoundingMode.HALF_UP));
                    review.alerts().forEach(alert -> lines.add("- " + alert.title() + ": " + alert.detail()));
                } else {
                    lines.add("Cost review unavailable or billing not final. This is not zero spend.");
                }
            } catch (RuntimeException ex) {
                lines.add("Cost Explorer unavailable; review the role's billing permissions and Cost Explorer activation.");
            }
        }
        lines.add("Read-only review. Estimates are not realized savings. No AWS resources were modified.");
        lines.add("Open scan: " + properties.frontendOrigin() + "/?scan=" + scan.getId());
        return new Draft(owner.getEmail(), String.join("\n", lines));
    }

    private record Draft(String recipient, String text) {
    }
}
