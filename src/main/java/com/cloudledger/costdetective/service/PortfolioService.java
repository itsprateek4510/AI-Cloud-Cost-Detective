package com.cloudledger.costdetective.service;

import com.cloudledger.costdetective.dto.PortfolioDtos.*;
import com.cloudledger.costdetective.exception.ApiException;
import com.cloudledger.costdetective.model.AwsAccount;
import com.cloudledger.costdetective.model.Finding;
import com.cloudledger.costdetective.model.ResourceReview;
import com.cloudledger.costdetective.model.Scan;
import com.cloudledger.costdetective.repository.AwsAccountRepository;
import com.cloudledger.costdetective.repository.FindingRepository;
import com.cloudledger.costdetective.repository.ResourceReviewRepository;
import com.cloudledger.costdetective.repository.ScanQueryRepository;
import com.cloudledger.costdetective.repository.ScanRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Portfolio aggregation over the latest completed scan of each assessed AWS
 * account. Duplicate connections into one AWS account are counted once.
 */
@Service
public class PortfolioService {

    private static final List<String> REVIEW_STATUSES =
            List.of(ResourceReview.OPEN, ResourceReview.IN_PROGRESS, ResourceReview.RESOLVED, ResourceReview.DISMISSED);

    private final AwsAccountRepository accounts;
    private final ScanRepository scans;
    private final ScanQueryRepository scanQueries;
    private final FindingRepository findings;
    private final ResourceReviewRepository reviews;
    private final TransactionTemplate transactionTemplate;

    public PortfolioService(AwsAccountRepository accounts, ScanRepository scans, ScanQueryRepository scanQueries,
                            FindingRepository findings, ResourceReviewRepository reviews,
                            PlatformTransactionManager transactionManager) {
        this.accounts = accounts;
        this.scans = scans;
        this.scanQueries = scanQueries;
        this.findings = findings;
        this.reviews = reviews;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    @Transactional(readOnly = true)
    public PortfolioResponse portfolio(Long userId) {
        return snapshot(userId).portfolio();
    }

    @Transactional(readOnly = true)
    public OpportunitiesResponse opportunities(Long userId, String status, String severity, String search,
                                               int limit, int offset) {
        if (status != null && !REVIEW_STATUSES.contains(status)) {
            throw new ApiException(org.springframework.http.HttpStatus.UNPROCESSABLE_ENTITY, "Invalid review status");
        }
        if (severity != null && !Set.of("high", "medium", "low").contains(severity)) {
            throw new ApiException(org.springframework.http.HttpStatus.UNPROCESSABLE_ENTITY, "Invalid severity");
        }
        String needle = search == null ? "" : search.strip().toLowerCase(Locale.ROOT);
        List<OpportunityResponse> items = snapshot(userId).opportunities().stream()
                .filter(item -> status == null || status.equals(item.review().status()))
                .filter(item -> severity == null || severity.equals(item.severity()))
                .filter(item -> needle.isEmpty() || (item.title() + " " + item.resourceId() + " "
                        + item.ruleId() + " " + item.review().owner()).toLowerCase(Locale.ROOT).contains(needle))
                .toList();
        int from = Math.min(offset, items.size());
        int to = Math.min(from + limit, items.size());
        return new OpportunitiesResponse(items.subList(from, to), items.size(), limit, offset);
    }

    /**
     * Locking the connection, not just the review row, serializes both the first
     * insert and later edits for the same resource.
     */
    public ReviewResponse updateReview(Long userId, Long findingId, ReviewUpdateRequest request) {
        return transactionTemplate.execute(status -> {
            Object[] row = findings.findOwnedWithAccount(findingId, userId)
                    .orElseThrow(() -> ApiException.notFound("Finding not found"));
            Finding finding = (Finding) row[0];
            Long accountId = (Long) row[1];
            accounts.lockById(accountId).orElseThrow(() -> ApiException.notFound("Finding not found"));

            String key = resourceKey(finding);
            var id = new com.cloudledger.costdetective.model.ResourceReviewId(accountId, key);
            ResourceReview review = reviews.findById(id).orElse(null);
            int currentRevision = review == null ? 0 : review.getRevision();
            if (currentRevision != request.expectedRevision()) {
                throw ApiException.conflict(
                        "This action was updated elsewhere. Refresh the action board before editing again.");
            }
            if (review == null) {
                review = new ResourceReview(accountId, key);
            }
            review.setStatus(request.status());
            review.setOwner(request.owner() == null ? "" : request.owner().strip());
            review.setNote(request.note() == null ? "" : request.note().strip());
            review.setRevision(request.expectedRevision() + 1);
            review.setUpdatedAt(OffsetDateTime.now(ZoneOffset.UTC));
            reviews.save(review);
            return new ReviewResponse(review.getStatus(), review.getOwner(), review.getNote(),
                    review.getRevision(), review.getUpdatedAt());
        });
    }

    @Transactional(readOnly = true)
    public String executiveBrief(Long userId) {
        PortfolioResponse data = snapshot(userId).portfolio();
        List<String> lines = new ArrayList<>();
        lines.add("CloudLedger | Executive cost review");
        lines.add("Generated: " + data.generatedAt());
        lines.add("Assessed AWS accounts: " + data.assessedAccounts());
        lines.add("Findings: " + data.totals().findingsCount());
        lines.add("Estimated monthly opportunity (USD): " + money(data.totals().savingsMonthly()));
        lines.add("Annualized opportunity (USD, monthly x 12): " + money(data.totals().annualizedOpportunity()));
        lines.add("Open/in-progress opportunity (USD/month): " + money(data.totals().actionableMonthly()));
        lines.add("Stale accounts: " + data.staleAccounts());
        lines.add("Skipped checks: " + data.skippedChecksCount());
        lines.add("Duplicate connections excluded: " + data.duplicateConnections());
        lines.add("");
        lines.add("Review workflow (self-reported):");
        data.reviewCounts().forEach((status, count) -> lines.add(status + ": " + count));
        lines.add("");
        lines.add("Estimates are not realized savings or AWS billing quotes.");
        lines.add("Annualization assumes unchanged prices and resources; opportunities may overlap.");
        lines.add("Review states are user-reported, not verified remediation. No AWS resources were modified.");
        lines.add("Only the latest completed scan per connected AWS account is counted; stale data and skipped checks limit coverage.");
        return String.join("\n", lines) + "\n";
    }

    private Snapshot snapshot(Long userId) {
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        List<AwsAccount> accountsList = accounts.findByUserIdOrderByIdAsc(userId);
        List<Long> ids = accountsList.stream().map(AwsAccount::getId).toList();
        Map<Long, Scan> latest = scanQueries.latestByAccountIds(ids).stream()
                .collect(Collectors.toMap(Scan::getAccountId, scan -> scan));
        Map<Long, Scan> completed = scanQueries.latestCompletedByAccountIds(ids).stream()
                .collect(Collectors.toMap(Scan::getAccountId, scan -> scan));

        Map<String, List<AwsAccount>> groups = new LinkedHashMap<>();
        for (AwsAccount account : accountsList) {
            if (!account.isVerified()) {
                continue;
            }
            String[] arn = account.getRoleArn().split(":");
            if (arn.length > 4) {
                groups.computeIfAbsent(arn[1] + ":" + arn[4], key -> new ArrayList<>()).add(account);
            }
        }
        Set<Long> selected = new HashSet<>();
        for (List<AwsAccount> group : groups.values()) {
            group.stream()
                    .filter(account -> completed.containsKey(account.getId()))
                    .max(Comparator.comparing((AwsAccount account) -> completed.get(account.getId()).getCreatedAt())
                            .thenComparing(account -> completed.get(account.getId()).getId()))
                    .ifPresent(account -> selected.add(account.getId()));
        }

        Map<Long, Long> scanAccount = new HashMap<>();
        selected.forEach(accountId -> scanAccount.put(completed.get(accountId).getId(), accountId));
        List<Long> selectedScans = new ArrayList<>(scanAccount.keySet());

        Map<String, ResourceReview> reviewIndex = selected.isEmpty() ? Map.of()
                : reviews.findByAccountIdIn(selected).stream()
                .collect(Collectors.toMap(review -> review.getAccountId() + "|" + review.getResourceKey(),
                        review -> review));
        List<Finding> rows = selectedScans.isEmpty() ? List.of()
                : findings.findByScanIdInOrderBySavingsMonthlyDescIdAsc(selectedScans);

        Map<Long, long[]> accountCounts = new HashMap<>();
        Map<Long, BigDecimal> accountSavings = new HashMap<>();
        Map<String, long[]> serviceCounts = new LinkedHashMap<>();
        Map<String, BigDecimal> serviceSavings = new LinkedHashMap<>();
        Map<String, Integer> reviewCounts = new LinkedHashMap<>();
        REVIEW_STATUSES.forEach(status -> reviewCounts.put(status, 0));

        List<OpportunityResponse> opportunities = new ArrayList<>();
        BigDecimal actionable = BigDecimal.ZERO.setScale(2);
        for (Finding finding : rows) {
            Long accountId = scanAccount.get(finding.getScanId());
            ResourceReview review = reviewIndex.get(accountId + "|" + resourceKey(finding));
            ReviewResponse reviewResponse = review == null
                    ? new ReviewResponse(ResourceReview.OPEN, "", "", 0, null)
                    : new ReviewResponse(review.getStatus(), review.getOwner(), review.getNote(),
                    review.getRevision(), review.getUpdatedAt());
            opportunities.add(new OpportunityResponse(
                    finding.getId(), finding.getRuleId(), finding.getResourceId(), finding.getResourceType(),
                    finding.getRegion(), finding.getSeverity(), finding.getTitle(), finding.getDescription(),
                    finding.getSavingsMonthly(), finding.getDetails(), accountId, finding.getScanId(), reviewResponse));

            reviewCounts.merge(reviewResponse.status(), 1, Integer::sum);
            if (ResourceReview.OPEN.equals(reviewResponse.status())
                    || ResourceReview.IN_PROGRESS.equals(reviewResponse.status())) {
                actionable = actionable.add(finding.getSavingsMonthly());
            }
            accountCounts.computeIfAbsent(accountId, key -> new long[1])[0]++;
            accountSavings.merge(accountId, finding.getSavingsMonthly(), BigDecimal::add);
            serviceCounts.computeIfAbsent(finding.getResourceType(), key -> new long[1])[0]++;
            serviceSavings.merge(finding.getResourceType(), finding.getSavingsMonthly(), BigDecimal::add);
        }

        List<AccountCoverage> coverage = new ArrayList<>();
        for (AwsAccount account : accountsList) {
            Scan scan = completed.get(account.getId());
            Scan last = latest.get(account.getId());
            OffsetDateTime scannedAt = scan == null ? null : (scan.getCompletedAt() != null
                    ? scan.getCompletedAt() : scan.getCreatedAt());
            boolean stale = scannedAt != null && scannedAt.isBefore(now.minus(7, ChronoUnit.DAYS));
            coverage.add(new AccountCoverage(
                    account.getId(), account.isVerified(), selected.contains(account.getId()),
                    last == null ? null : last.getId(), last == null ? null : last.getStatus(),
                    scan == null ? null : scan.getId(), scannedAt, stale,
                    (int) accountCounts.getOrDefault(account.getId(), new long[1])[0],
                    accountSavings.getOrDefault(account.getId(), BigDecimal.ZERO.setScale(2)),
                    scan == null || scan.getSkippedChecks() == null ? 0 : scan.getSkippedChecks().size()));
        }

        List<AccountCoverage> included = coverage.stream().filter(AccountCoverage::includedInTotals).toList();
        BigDecimal monthly = opportunities.stream().map(OpportunityResponse::savingsMonthly)
                .reduce(BigDecimal.ZERO.setScale(2), BigDecimal::add);
        int duplicateConnections = groups.values().stream().mapToInt(group -> group.size() - 1).sum();

        List<ServiceTotals> byService = serviceSavings.entrySet().stream()
                .map(entry -> new ServiceTotals(entry.getKey(),
                        (int) serviceCounts.get(entry.getKey())[0], entry.getValue()))
                .sorted(Comparator.comparing(ServiceTotals::savingsMonthly).reversed()
                        .thenComparing(ServiceTotals::service))
                .toList();

        List<OpportunityResponse> top = opportunities.stream()
                .filter(item -> ResourceReview.OPEN.equals(item.review().status())
                        || ResourceReview.IN_PROGRESS.equals(item.review().status()))
                .limit(5)
                .toList();

        PortfolioResponse portfolio = new PortfolioResponse(
                now,
                accountsList.size(),
                (int) coverage.stream().filter(AccountCoverage::verified).count(),
                selected.size(),
                duplicateConnections,
                (int) included.stream().filter(AccountCoverage::stale).count(),
                included.stream().mapToInt(AccountCoverage::skippedChecksCount).sum(),
                new PortfolioTotals(opportunities.size(), monthly, monthly.multiply(BigDecimal.valueOf(12)), actionable),
                reviewCounts,
                byService,
                coverage,
                top);
        return new Snapshot(portfolio, opportunities);
    }

    static String resourceKey(Finding finding) {
        String identity = "[" + ascii(finding.getRuleId()) + ", " + ascii(finding.getResourceId()) + ", "
                + ascii(finding.getResourceType()) + ", " + ascii(finding.getRegion()) + "]";
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(identity.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder();
            for (byte value : digest) {
                hex.append(String.format("%02x", value));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 is unavailable", ex);
        }
    }

    /** Matches Python json.dumps(..., ensure_ascii=True) including its ", " separators. */
    private static String ascii(String value) {
        String safe = value == null ? "" : value;
        StringBuilder out = new StringBuilder("\"");
        for (int i = 0; i < safe.length(); i++) {
            char character = safe.charAt(i);
            switch (character) {
                case '"' -> out.append("\\\"");
                case '\\' -> out.append("\\\\");
                case '\n' -> out.append("\\n");
                case '\r' -> out.append("\\r");
                case '\t' -> out.append("\\t");
                case '\b' -> out.append("\\b");
                case '\f' -> out.append("\\f");
                default -> {
                    if (character < 0x20 || character >= 0x7f) {
                        out.append(String.format("\\u%04x", (int) character));
                    } else {
                        out.append(character);
                    }
                }
            }
        }
        return out.append('"').toString();
    }

    private static String money(BigDecimal value) {
        return value.setScale(2, java.math.RoundingMode.HALF_UP).toPlainString();
    }

    private record Snapshot(PortfolioResponse portfolio, List<OpportunityResponse> opportunities) {
    }
}
