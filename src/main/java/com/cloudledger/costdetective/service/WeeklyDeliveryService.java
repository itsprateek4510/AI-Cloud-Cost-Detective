package com.cloudledger.costdetective.service;

import com.cloudledger.costdetective.config.AppProperties;
import com.cloudledger.costdetective.dto.ReportDtos.AiReportResponse;
import com.cloudledger.costdetective.model.AwsAccount;
import com.cloudledger.costdetective.model.Finding;
import com.cloudledger.costdetective.model.Scan;
import com.cloudledger.costdetective.model.User;
import com.cloudledger.costdetective.model.WeeklyDelivery;
import com.cloudledger.costdetective.repository.AwsAccountRepository;
import com.cloudledger.costdetective.repository.FindingRepository;
import com.cloudledger.costdetective.repository.ScanRepository;
import com.cloudledger.costdetective.repository.UserRepository;
import com.cloudledger.costdetective.repository.WeeklyDeliveryRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Legacy operator-managed weekly delivery, kept separate from the customer
 * AccountAutomation feature. It is disabled unless DELIVERY_CHANNEL and an
 * explicit DELIVERY_USER_IDS allowlist are configured. Each account/week gets
 * one deduplicated record and one send attempt.
 */
@Slf4j
@Service
public class WeeklyDeliveryService {

    private static final String SUBJECT = "Your weekly AWS Cost Detective report";
    private static final String FAILURE_MESSAGE =
            "Weekly report could not be delivered; check worker, AWS and delivery configuration.";

    private final WeeklyDeliveryRepository deliveries;
    private final AwsAccountRepository accounts;
    private final ScanRepository scans;
    private final FindingRepository findings;
    private final UserRepository users;
    private final CostService costService;
    private final ReportService reportService;
    private final ReportSender sender;
    private final AppProperties properties;
    private final TransactionTemplate transactionTemplate;

    public WeeklyDeliveryService(WeeklyDeliveryRepository deliveries,
                                 AwsAccountRepository accounts,
                                 ScanRepository scans,
                                 FindingRepository findings,
                                 UserRepository users,
                                 CostService costService,
                                 ReportService reportService,
                                 ReportSender sender,
                                 AppProperties properties,
                                 PlatformTransactionManager transactionManager) {
        this.deliveries = deliveries;
        this.accounts = accounts;
        this.scans = scans;
        this.findings = findings;
        this.users = users;
        this.costService = costService;
        this.reportService = reportService;
        this.sender = sender;
        this.properties = properties;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    public boolean configured() {
        return !properties.deliveryUserIds().isEmpty()
                && sender.configured(properties.getDeliveryChannel());
    }

    /** True during the configured UTC minute, so a one-minute scheduler runs once. */
    public boolean isDispatchTime(OffsetDateTime now) {
        AppProperties.WeeklyReport schedule = properties.getWeeklyReport();
        return now.getDayOfWeek().getValue() - 1 == schedule.getDay()
                && now.getHour() == schedule.getHour()
                && now.getMinute() == schedule.getMinute();
    }

    /** Creates one pending scan and delivery record per eligible account/week. */
    public int dispatchWeekly(OffsetDateTime now) {
        if (!configured()) {
            return 0;
        }
        LocalDate weekStart = now.toLocalDate().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        int created = 0;
        for (AwsAccount account : accounts.findWeeklyEligible(properties.deliveryUserIds())) {
            try {
                Integer result = transactionTemplate.execute(status -> dispatchOne(account.getId(), weekStart));
                if (result != null) {
                    created += result;
                }
            } catch (DataIntegrityViolationException ex) {
                // Another instance already claimed this account/week.
            }
        }
        return created;
    }

    private Integer dispatchOne(Long accountId, LocalDate weekStart) {
        AwsAccount account = accounts.lockById(accountId).orElse(null);
        if (account == null || !account.isVerified()
                || !properties.deliveryUserIds().contains(account.getUserId())) {
            return 0;
        }
        if (deliveries.findByAccountIdAndWeekStart(accountId, weekStart).isPresent()) {
            return 0;
        }
        if (scans.existsByAccountIdAndStatusIn(accountId, Set.of(Scan.PENDING, Scan.RUNNING))) {
            return 0;
        }
        Scan scan = Scan.pending(accountId);
        scans.saveAndFlush(scan);

        WeeklyDelivery delivery = new WeeklyDelivery();
        delivery.setAccountId(accountId);
        delivery.setScanId(scan.getId());
        delivery.setWeekStart(weekStart);
        delivery.setChannel(properties.getDeliveryChannel());
        delivery.setStatus("pending");
        deliveries.save(delivery);
        return 1;
    }

    /** Sends reports whose scans reached a terminal state. Failures are final. */
    public int deliverPending() {
        if (!configured()) {
            return 0;
        }
        int sent = 0;
        for (WeeklyDelivery delivery : deliveries.findByStatusOrderByIdAsc("pending")) {
            try {
                if (deliver(delivery.getId())) {
                    sent++;
                }
            } catch (RuntimeException ex) {
                log.error("Weekly delivery {} failed", delivery.getId(), ex);
            }
        }
        return sent;
    }

    public boolean deliver(Long deliveryId) {
        Integer claimed = transactionTemplate.execute(status -> deliveries.claim(deliveryId));
        if (claimed == null || claimed != 1) {
            return false;
        }
        Draft draft = transactionTemplate.execute(status -> compose(deliveryId));
        if (draft == null) {
            // The scan is still running: release the claim so a later poll retries.
            transactionTemplate.executeWithoutResult(tx -> deliveries.findById(deliveryId)
                    .filter(delivery -> "running".equals(delivery.getStatus()))
                    .ifPresent(delivery -> delivery.setStatus("pending")));
            return false;
        }
        String status;
        String error = null;
        try {
            sender.send(draft.channel(), draft.recipient(), SUBJECT, draft.text());
            status = "sent";
        } catch (RuntimeException ex) {
            log.error("Weekly {} delivery {} failed ({})", draft.channel(), deliveryId,
                    ex.getClass().getSimpleName());
            status = "failed";
            error = "Report delivery could not be confirmed. Check the operator delivery configuration. "
                    + "No automatic retry was attempted.";
        }
        final String deliveryStatus = status;
        final String failure = error;
        transactionTemplate.executeWithoutResult(tx -> deliveries.findById(deliveryId).ifPresent(delivery -> {
            if (!"running".equals(delivery.getStatus())) {
                return;
            }
            delivery.setStatus(deliveryStatus);
            if (failure != null) {
                delivery.setErrorMessage(failure);
            } else {
                delivery.setSentAt(now());
            }
        }));
        return "sent".equals(deliveryStatus);
    }

    private Draft compose(Long deliveryId) {
        WeeklyDelivery delivery = deliveries.findById(deliveryId).orElse(null);
        if (delivery == null || !"running".equals(delivery.getStatus())) {
            return null;
        }
        AwsAccount account = accounts.findById(delivery.getAccountId()).orElse(null);
        if (account == null || !account.isVerified()
                || !properties.deliveryUserIds().contains(account.getUserId())) {
            delivery.setStatus("failed");
            delivery.setErrorMessage("Delivery consent or account verification changed.");
            return null;
        }
        User owner = users.findById(account.getUserId()).orElse(null);
        Scan scan = scans.findById(delivery.getScanId()).orElse(null);
        if (owner == null || scan == null) {
            delivery.setStatus("failed");
            delivery.setErrorMessage(FAILURE_MESSAGE);
            return null;
        }
        if (!Scan.COMPLETED.equals(scan.getStatus()) && !Scan.FAILED.equals(scan.getStatus())) {
            return null;
        }

        List<Finding> rows = findings.findByScanIdOrderBySavingsMonthlyDescIdAsc(scan.getId());
        BigDecimal total = rows.stream().map(Finding::getSavingsMonthly)
                .reduce(BigDecimal.ZERO.setScale(2), BigDecimal::add);

        List<String> lines = new ArrayList<>();
        lines.add("Weekly AWS Cost Detective report");
        lines.add("Connection #" + account.getId() + " | scan #" + scan.getId() + " | " + scan.getStatus());
        lines.add("Estimated monthly savings: USD " + money(total));
        lines.add("Findings: " + rows.size() + " | skipped checks: "
                + (scan.getSkippedChecks() == null ? 0 : scan.getSkippedChecks().size()));
        rows.stream().limit(5).forEach(finding -> lines.add("- " + finding.getTitle() + ": "
                + finding.getResourceId() + " (" + finding.getRegion() + ") | USD "
                + money(finding.getSavingsMonthly()) + "/month"));
        if (scan.getErrorMessage() != null && !scan.getErrorMessage().isBlank()) {
            lines.add(scan.getErrorMessage());
        }
        if (Scan.COMPLETED.equals(scan.getStatus())) {
            lines.add(aiSummary(account.getUserId(), scan.getId()));
        }
        appendCosts(lines, account.getId());
        lines.add("Review dependencies before changes. Estimates are not billing quotes; no resources were modified.");
        lines.add("Open report: " + properties.frontendOrigin() + "/?scan=" + scan.getId());

        return new Draft(delivery.getChannel(), owner.getEmail(), String.join("\n", lines));
    }

    private String aiSummary(Long userId, Long scanId) {
        try {
            AiReportResponse response = reportService.generate(userId, scanId);
            if (response.report() != null && response.report().executiveSummary() != null) {
                return response.report().executiveSummary();
            }
        } catch (RuntimeException ex) {
            log.info("Weekly AI summary unavailable for scan {} ({})", scanId, ex.getClass().getSimpleName());
        }
        return "AI summary unavailable; deterministic findings are still included.";
    }

    @SuppressWarnings("unchecked")
    private void appendCosts(List<String> lines, Long accountId) {
        try {
            Map<String, Object> costs = costService.getCostData(accountId);
            if (Boolean.TRUE.equals(costs.get("available"))) {
                lines.add("Previous completed months' spend: " + costs.get("currency") + " "
                        + money(new BigDecimal(String.valueOf(costs.get("total")))));
                if (costs.get("services") instanceof List<?> services) {
                    for (Object raw : services.stream().limit(5).toList()) {
                        Map<String, Object> service = (Map<String, Object>) raw;
                        lines.add("- " + service.get("service") + ": " + costs.get("currency") + " "
                                + money(new BigDecimal(String.valueOf(service.get("total")))));
                    }
                }
            } else {
                lines.add("Cost Explorer unavailable; review the role's billing permissions and Cost Explorer activation.");
            }
        } catch (RuntimeException ex) {
            lines.add("Cost Explorer unavailable; review the role's billing permissions and Cost Explorer activation.");
        }
    }

    private static String money(BigDecimal value) {
        return value.setScale(2, RoundingMode.HALF_EVEN).toPlainString();
    }

    private static OffsetDateTime now() {
        return OffsetDateTime.now(ZoneOffset.UTC);
    }

    private record Draft(String channel, String recipient, String text) {
    }
}
