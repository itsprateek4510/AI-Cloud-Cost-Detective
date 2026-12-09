package com.cloudledger.costdetective.service;

import com.cloudledger.costdetective.dto.ReportDtos.Action;
import com.cloudledger.costdetective.dto.ReportDtos.AiReport;
import com.cloudledger.costdetective.dto.ReportDtos.AiReportResponse;
import com.cloudledger.costdetective.exception.ApiException;
import com.cloudledger.costdetective.llm.GeminiClient;
import com.cloudledger.costdetective.llm.NarrativeValidator;
import com.cloudledger.costdetective.llm.PromptPreparer;
import com.cloudledger.costdetective.model.Finding;
import com.cloudledger.costdetective.model.Scan;
import com.cloudledger.costdetective.model.StoredReport;
import com.cloudledger.costdetective.repository.FindingRepository;
import com.cloudledger.costdetective.repository.ScanRepository;
import com.cloudledger.costdetective.repository.StoredReportRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;

@Slf4j
@Service
public class ReportService {

    private final ScanRepository scans;
    private final FindingRepository findings;
    private final StoredReportRepository reports;
    private final GeminiClient gemini;
    private final ObjectMapper objectMapper;

    public ReportService(ScanRepository scans, FindingRepository findings,
                         StoredReportRepository reports, GeminiClient gemini, ObjectMapper objectMapper) {
        this.scans = scans;
        this.findings = findings;
        this.reports = reports;
        this.gemini = gemini;
        this.objectMapper = objectMapper;
    }

    /**
     * Row-locks the scan so concurrent callers pay for at most one model call
     * and the second reads the committed cache.
     */
    @Transactional
    public AiReportResponse generate(Long userId, Long scanId) {
        Scan scan = scans.lockOwned(scanId, userId).orElseThrow(() -> ApiException.notFound("Scan not found"));
        Optional<StoredReport> cached = reports.findByScanId(scanId);
        if (cached.isPresent()) {
            return new AiReportResponse(scanId, false, toReport(cached.get().getContent()));
        }
        if (!Scan.COMPLETED.equals(scan.getStatus())) {
            throw ApiException.conflict("Complete the scan before generating a report");
        }

        List<Finding> rows = findings.findByScanIdOrderBySavingsMonthlyDescIdAsc(scanId);
        int skipped = scan.getSkippedChecks() == null ? 0 : scan.getSkippedChecks().size();

        AiReport report;
        try {
            Map<String, Object> payload = PromptPreparer.prepare(rows, skipped);
            report = generateReport(payload, skipped);
        } catch (Exception ex) {
            log.info("AI summary unavailable for scan {} ({})", scanId, ex.getClass().getSimpleName());
            return new AiReportResponse(scanId, true, null);
        }

        @SuppressWarnings("unchecked")
        Map<String, Object> content = objectMapper.convertValue(report, Map.class);
        reports.save(new StoredReport(scanId, content));
        return new AiReportResponse(scanId, false, report);
    }

    @Transactional(readOnly = true)
    public AiReportResponse get(Long userId, Long scanId) {
        scans.findOwned(scanId, userId).orElseThrow(() -> ApiException.notFound("Scan not found"));
        StoredReport stored = reports.findByScanId(scanId)
                .orElseThrow(() -> ApiException.notFound("No cached report; generate it first"));
        return new AiReportResponse(scanId, false, toReport(stored.getContent()));
    }

    private AiReport generateReport(Map<String, Object> payload, int skippedChecks) {
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> prepared = (List<Map<String, Object>>) payload.get("findings");
        if (prepared.isEmpty()) {
            return new AiReport(
                    "No findings were detected by the completed checks. Review skipped checks before concluding the account is healthy.",
                    List.of(),
                    skippedChecks > 0 ? List.of("Skipped checks leave incomplete coverage.") : List.of());
        }
        String json = gemini.generateJson(payload);
        AiReport report;
        try {
            report = objectMapper.readValue(json, AiReport.class);
        } catch (Exception ex) {
            throw new GeminiClient.AiUnavailableException("AI summary unavailable", ex);
        }
        validate(report, prepared, skippedChecks);
        return report;
    }

    private void validate(AiReport report, List<Map<String, Object>> prepared, int skippedChecks) {
        if (report.topActions() == null || report.risks() == null) {
            throw new IllegalArgumentException("Report structure is invalid");
        }
        Set<Long> allowed = new HashSet<>();
        prepared.forEach(item -> allowed.add(((Number) item.get("id")).longValue()));

        NarrativeValidator.requireNarrative(report.executiveSummary());
        List<Long> references = new ArrayList<>();
        for (Action action : report.topActions()) {
            NarrativeValidator.requireNarrative(action.title());
            NarrativeValidator.requireNarrative(action.why());
            NarrativeValidator.requireNarrative(action.fixHint());
            if (action.findingIds() == null || action.findingIds().isEmpty() || action.findingIds().size() > 20) {
                throw new IllegalArgumentException("Actions must reference supplied findings");
            }
            for (Long id : action.findingIds()) {
                if (id == null || id < 1) {
                    throw new IllegalArgumentException("Actions must reference supplied findings");
                }
                references.add(id);
            }
        }
        if (report.risks().size() > 10) {
            throw new IllegalArgumentException("Too many risks were supplied");
        }
        for (String risk : report.risks()) {
            NarrativeValidator.requireNarrative(risk);
        }
        if (report.topActions().size() != Math.min(3, allowed.size())
                || !allowed.containsAll(references)
                || references.size() != new HashSet<>(references).size()) {
            throw new IllegalArgumentException(
                    "Actions must reference distinct supplied findings and match the required action count");
        }
        if (skippedChecks > 0 && report.risks().isEmpty()) {
            throw new IllegalArgumentException("Incomplete scans require a risk disclosure");
        }
    }

    private AiReport toReport(Map<String, Object> content) {
        return objectMapper.convertValue(content, AiReport.class);
    }
}
