package com.cloudledger.costdetective.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;

public final class ReportDtos {

    private ReportDtos() {
    }

    public record Action(
            @NotBlank @Size(max = 2000) String title,
            @NotBlank @Size(max = 2000) String why,
            @NotBlank @Size(max = 2000) String fixHint,
            @NotNull @Size(min = 1, max = 20) List<@NotNull @Min(1) Long> findingIds) {
    }

    public record AiReport(
            @NotBlank @Size(max = 2000) String executiveSummary,
            @NotNull @Size(max = 3) List<@Valid Action> topActions,
            @NotNull @Size(max = 10) List<@NotBlank @Size(max = 2000) String> risks) {
    }

    public record AiReportResponse(Long scanId, boolean aiSummaryUnavailable, AiReport report) {
    }
}
