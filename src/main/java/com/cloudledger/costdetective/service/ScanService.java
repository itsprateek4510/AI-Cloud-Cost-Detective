package com.cloudledger.costdetective.service;

import com.cloudledger.costdetective.dto.ScanDtos.*;
import com.cloudledger.costdetective.exception.ApiException;
import com.cloudledger.costdetective.model.AwsAccount;
import com.cloudledger.costdetective.model.Finding;
import com.cloudledger.costdetective.model.Scan;
import com.cloudledger.costdetective.repository.AwsAccountRepository;
import com.cloudledger.costdetective.repository.FindingRepository;
import com.cloudledger.costdetective.repository.ScanQueryRepository;
import com.cloudledger.costdetective.repository.ScanRepository;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
public class ScanService {

    private static final Set<String> ACTIVE = Set.of(Scan.PENDING, Scan.RUNNING);
    private static final Set<String> STATUSES = Set.of(Scan.PENDING, Scan.RUNNING, Scan.COMPLETED, Scan.FAILED);

    private final ScanRepository scans;
    private final ScanQueryRepository scanQueries;
    private final FindingRepository findings;
    private final AwsAccountRepository accounts;

    public ScanService(ScanRepository scans, ScanQueryRepository scanQueries,
                       FindingRepository findings, AwsAccountRepository accounts) {
        this.scans = scans;
        this.scanQueries = scanQueries;
        this.findings = findings;
        this.accounts = accounts;
    }

    @Transactional(readOnly = true)
    public ScanHistoryResponse history(Long userId, Long accountId, String status, int limit, int offset) {
        if (status != null && !STATUSES.contains(status)) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "Invalid scan status");
        }
        if (accountId != null && accounts.findOwnedId(accountId, userId).isEmpty()) {
            throw ApiException.notFound("Account not found");
        }
        long total = scans.countHistory(userId, accountId, status);
        List<ScanSummary> items = scanQueries.history(userId, accountId, status, limit, offset).stream()
                .map(row -> summary((Scan) row[0], ((Number) row[1]).intValue(), (BigDecimal) row[2]))
                .toList();
        return new ScanHistoryResponse(items, total, limit, offset);
    }

    @Transactional
    public ScanQueuedResponse start(Long userId, Long accountId) {
        AwsAccount account = accounts.findLockedByIdAndUserId(accountId, userId)
                .orElseThrow(() -> ApiException.notFound("Account not found"));
        if (!account.isVerified()) {
            throw ApiException.conflict("Verify this AWS account before scanning");
        }
        if (scans.existsByAccountIdAndStatusIn(account.getId(), ACTIVE)) {
            throw ApiException.conflict("A scan is already queued or running for this account. Open it from scan history.");
        }
        Scan scan = Scan.pending(account.getId());
        scans.save(scan);
        return new ScanQueuedResponse(scan.getId());
    }

    @Transactional(readOnly = true)
    public ScanResponse get(Long userId, Long scanId) {
        Scan scan = scans.findOwned(scanId, userId).orElseThrow(() -> ApiException.notFound("Scan not found"));
        List<Finding> rows = findings.findByScanIdOrderBySavingsMonthlyDescIdAsc(scanId);
        BigDecimal savings = sum(rows);
        return new ScanResponse(scan.getId(), scan.getAccountId(), scan.getStatus(), scan.getProgress(),
                new Totals(rows.size(), savings),
                rows.stream().map(DtoMapper::finding).toList(),
                scan.getSkippedChecks(), scan.getErrorMessage(), scan.getCreatedAt(), scan.getCompletedAt());
    }

    @Transactional(readOnly = true)
    public String exportCsv(Long userId, Long scanId) {
        Scan scan = scans.findOwned(scanId, userId).orElseThrow(() -> ApiException.notFound("Scan not found"));
        if (!Scan.COMPLETED.equals(scan.getStatus())) {
            throw ApiException.conflict("Complete the scan before exporting findings");
        }
        StringBuilder csv = new StringBuilder();
        csv.append(CsvWriter.row(List.of("finding_id", "rule_id", "resource_id", "resource_type",
                "region", "severity", "title", "description", "savings_monthly_usd")));
        for (Finding finding : findings.findByScanIdOrderBySavingsMonthlyDescIdAsc(scanId)) {
            csv.append(CsvWriter.row(List.of(
                    String.valueOf(finding.getId()),
                    finding.getRuleId(),
                    finding.getResourceId(),
                    finding.getResourceType(),
                    finding.getRegion(),
                    finding.getSeverity(),
                    finding.getTitle(),
                    finding.getDescription(),
                    finding.getSavingsMonthly().setScale(2, java.math.RoundingMode.HALF_UP).toPlainString())));
        }
        return csv.toString();
    }

    @Transactional(readOnly = true)
    public ScanComparisonResponse comparison(Long userId, Long scanId, Long baselineId) {
        Scan scan = scans.findOwned(scanId, userId).orElseThrow(() -> ApiException.notFound("Scan not found"));
        if (!Scan.COMPLETED.equals(scan.getStatus())) {
            throw ApiException.conflict("Complete the scan before comparing findings");
        }
        if (baselineId != null && baselineId.equals(scanId)) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "Choose a different baseline scan");
        }

        Scan baseline;
        if (baselineId == null) {
            baseline = scans.findCompletedBaseline(scan.getAccountId(), scan.getId(), scan.getCreatedAt(),
                            PageRequest.of(0, 1))
                    .stream().findFirst()
                    .orElseThrow(() -> ApiException.notFound("No completed baseline scan found for this account"));
        } else {
            baseline = scans.findById(baselineId)
                    .filter(candidate -> candidate.getAccountId().equals(scan.getAccountId()))
                    .orElseThrow(() -> ApiException.notFound("No completed baseline scan found for this account"));
            if (!Scan.COMPLETED.equals(baseline.getStatus())) {
                throw ApiException.conflict("The baseline scan must be completed");
            }
        }

        Map<String, Finding> current = index(findings.findByScanIdOrderByIdAsc(scan.getId()));
        Map<String, Finding> previous = index(findings.findByScanIdOrderByIdAsc(baseline.getId()));
        List<FindingResponse> newFindings = new ArrayList<>();
        List<FindingResponse> resolvedFindings = new ArrayList<>();
        current.forEach((key, finding) -> {
            if (!previous.containsKey(key)) {
                newFindings.add(DtoMapper.finding(finding));
            }
        });
        previous.forEach((key, finding) -> {
            if (!current.containsKey(key)) {
                resolvedFindings.add(DtoMapper.finding(finding));
            }
        });
        long unchanged = current.keySet().stream().filter(previous::containsKey).count();
        return new ScanComparisonResponse(scan.getId(), baseline.getId(), newFindings.size(),
                resolvedFindings.size(), (int) unchanged,
                sum(new ArrayList<>(current.values())).subtract(sum(new ArrayList<>(previous.values()))),
                newFindings, resolvedFindings);
    }

    static BigDecimal sum(List<Finding> rows) {
        return rows.stream().map(Finding::getSavingsMonthly)
                .reduce(BigDecimal.ZERO.setScale(2), BigDecimal::add);
    }

    private static Map<String, Finding> index(List<Finding> rows) {
        Map<String, Finding> indexed = new LinkedHashMap<>();
        for (Finding finding : rows) {
            indexed.put(String.join("|", finding.getRuleId(), finding.getResourceId(),
                    finding.getResourceType(), finding.getRegion()), finding);
        }
        return indexed;
    }

    private static ScanSummary summary(Scan scan, int findingsCount, BigDecimal savings) {
        return new ScanSummary(scan.getId(), scan.getAccountId(), scan.getStatus(), scan.getProgress(),
                new Totals(findingsCount, savings == null ? BigDecimal.ZERO.setScale(2) : savings),
                scan.getSkippedChecks() == null ? 0 : scan.getSkippedChecks().size(),
                scan.getErrorMessage(), scan.getCreatedAt(), scan.getStartedAt(), scan.getCompletedAt());
    }
}
