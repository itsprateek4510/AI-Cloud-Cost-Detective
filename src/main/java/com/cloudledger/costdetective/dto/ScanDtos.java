package com.cloudledger.costdetective.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

public final class ScanDtos {

    private ScanDtos() {
    }

    public record CreateScanRequest(@NotNull @Positive Long accountId) {
    }

    public record ScanQueuedResponse(Long scanId, String status) {
        public ScanQueuedResponse(Long scanId) {
            this(scanId, "pending");
        }
    }

    public record FindingResponse(
            Long id,
            String ruleId,
            String resourceId,
            String resourceType,
            String region,
            String severity,
            String title,
            String description,
            BigDecimal savingsMonthly,
            Map<String, Object> details) {
    }

    public record Totals(int findingsCount, BigDecimal savingsMonthly) {
    }

    public record ScanResponse(
            Long scanId,
            Long accountId,
            String status,
            int progress,
            Totals totals,
            List<FindingResponse> findings,
            List<Map<String, Object>> skippedChecks,
            String errorMessage,
            OffsetDateTime createdAt,
            OffsetDateTime completedAt) {
    }

    public record ScanSummary(
            Long scanId,
            Long accountId,
            String status,
            int progress,
            Totals totals,
            int skippedChecksCount,
            String errorMessage,
            OffsetDateTime createdAt,
            OffsetDateTime startedAt,
            OffsetDateTime completedAt) {
    }

    public record ScanHistoryResponse(List<ScanSummary> items, long total, int limit, int offset) {
    }

    public record ScanComparisonResponse(
            Long scanId,
            Long baselineScanId,
            int newCount,
            int resolvedCount,
            int unchangedCount,
            BigDecimal savingsChangeMonthly,
            List<FindingResponse> newFindings,
            List<FindingResponse> resolvedFindings) {
    }
}
