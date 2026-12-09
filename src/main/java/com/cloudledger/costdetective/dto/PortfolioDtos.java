package com.cloudledger.costdetective.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

public final class PortfolioDtos {

    private PortfolioDtos() {
    }

    public record ReviewResponse(
            String status,
            String owner,
            String note,
            int revision,
            OffsetDateTime updatedAt) {
    }

    public record ReviewUpdateRequest(
            @NotBlank
            @Pattern(regexp = "open|in_progress|resolved|dismissed", message = "must be open, in_progress, resolved or dismissed")
            String status,
            @Size(max = 120) String owner,
            @Size(max = 2000) String note,
            @NotNull @Min(0) Integer expectedRevision) {
    }

    public record OpportunityResponse(
            Long id,
            String ruleId,
            String resourceId,
            String resourceType,
            String region,
            String severity,
            String title,
            String description,
            BigDecimal savingsMonthly,
            Map<String, Object> details,
            Long accountId,
            Long scanId,
            ReviewResponse review) {
    }

    public record AccountCoverage(
            Long accountId,
            boolean verified,
            boolean includedInTotals,
            Long latestScanId,
            String latestStatus,
            Long completedScanId,
            OffsetDateTime lastScannedAt,
            boolean stale,
            int findingsCount,
            BigDecimal savingsMonthly,
            int skippedChecksCount) {
    }

    public record PortfolioTotals(
            int findingsCount,
            BigDecimal savingsMonthly,
            BigDecimal annualizedOpportunity,
            BigDecimal actionableMonthly) {
    }

    public record ServiceTotals(String service, int findingsCount, BigDecimal savingsMonthly) {
    }

    public record PortfolioResponse(
            OffsetDateTime generatedAt,
            int connectionCount,
            int verifiedConnections,
            int assessedAccounts,
            int duplicateConnections,
            int staleAccounts,
            int skippedChecksCount,
            PortfolioTotals totals,
            Map<String, Integer> reviewCounts,
            List<ServiceTotals> byService,
            List<AccountCoverage> accounts,
            List<OpportunityResponse> topOpportunities) {
    }

    public record OpportunitiesResponse(
            List<OpportunityResponse> items,
            int total,
            int limit,
            int offset) {
    }
}
