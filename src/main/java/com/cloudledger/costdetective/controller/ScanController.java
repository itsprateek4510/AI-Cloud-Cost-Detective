package com.cloudledger.costdetective.controller;

import com.cloudledger.costdetective.dto.ReportDtos.AiReportResponse;
import com.cloudledger.costdetective.dto.ScanDtos.*;
import com.cloudledger.costdetective.security.AppUserPrincipal;
import com.cloudledger.costdetective.service.ReportService;
import com.cloudledger.costdetective.service.ScanService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/scans")
@Validated
public class ScanController {

    private final ScanService scans;
    private final ReportService reports;

    public ScanController(ScanService scans, ReportService reports) {
        this.scans = scans;
        this.reports = reports;
    }

    @GetMapping
    public ScanHistoryResponse history(@AuthenticationPrincipal AppUserPrincipal user,
                                       @RequestParam(name = "account_id", required = false) Long accountId,
                                       @RequestParam(required = false) String status,
                                       @RequestParam(defaultValue = "20") @Min(1) @Max(100) int limit,
                                       @RequestParam(defaultValue = "0") @Min(0) int offset) {
        return scans.history(user.id(), accountId, status, limit, offset);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.ACCEPTED)
    public ScanQueuedResponse start(@AuthenticationPrincipal AppUserPrincipal user,
                                    @Valid @RequestBody CreateScanRequest request) {
        return scans.start(user.id(), request.accountId());
    }

    @GetMapping("/{scanId}")
    public ScanResponse get(@AuthenticationPrincipal AppUserPrincipal user, @PathVariable Long scanId) {
        return scans.get(user.id(), scanId);
    }

    @GetMapping(value = "/{scanId}/findings.csv", produces = "text/csv")
    public ResponseEntity<String> export(@AuthenticationPrincipal AppUserPrincipal user, @PathVariable Long scanId) {
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType("text/csv; charset=utf-8"))
                .header("Content-Disposition", "attachment; filename=\"scan-" + scanId + "-findings.csv\"")
                .header("Cache-Control", "no-store")
                .header("X-Content-Type-Options", "nosniff")
                .body(scans.exportCsv(user.id(), scanId));
    }

    @GetMapping("/{scanId}/comparison")
    public ScanComparisonResponse comparison(@AuthenticationPrincipal AppUserPrincipal user,
                                             @PathVariable Long scanId,
                                             @RequestParam(name = "baseline_id", required = false) Long baselineId) {
        return scans.comparison(user.id(), scanId, baselineId);
    }

    @PostMapping("/{scanId}/report")
    public AiReportResponse generateReport(@AuthenticationPrincipal AppUserPrincipal user, @PathVariable Long scanId) {
        return reports.generate(user.id(), scanId);
    }

    @GetMapping("/{scanId}/report")
    public AiReportResponse report(@AuthenticationPrincipal AppUserPrincipal user, @PathVariable Long scanId) {
        return reports.get(user.id(), scanId);
    }
}
