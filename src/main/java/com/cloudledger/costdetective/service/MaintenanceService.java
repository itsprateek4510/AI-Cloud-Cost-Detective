package com.cloudledger.costdetective.service;

import com.cloudledger.costdetective.model.ScheduledRun;
import com.cloudledger.costdetective.model.Scan;
import com.cloudledger.costdetective.model.WeeklyDelivery;
import com.cloudledger.costdetective.repository.ScanRepository;
import com.cloudledger.costdetective.repository.ScheduledRunRepository;
import com.cloudledger.costdetective.repository.WeeklyDeliveryRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;

/**
 * Recovers work abandoned by a crashed or restarted worker, and expires scans
 * that never started. Runs on startup and every five minutes.
 */
@Slf4j
@Service
@ConditionalOnProperty(prefix = "app.workers", name = "enabled", havingValue = "true", matchIfMissing = true)
public class MaintenanceService {

    private final ScanRepository scans;
    private final ScheduledRunRepository runs;
    private final WeeklyDeliveryRepository weeklyDeliveries;

    public MaintenanceService(ScanRepository scans, ScheduledRunRepository runs,
                              WeeklyDeliveryRepository weeklyDeliveries) {
        this.scans = scans;
        this.runs = runs;
        this.weeklyDeliveries = weeklyDeliveries;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void onStartup() {
        recover();
    }

    @Scheduled(fixedDelayString = "${app.maintenance.interval-ms:300000}")
    public void recover() {
        try {
            int recovered = failStale();
            if (recovered > 0) {
                log.info("Recovered {} abandoned scans", recovered);
            }
        } catch (RuntimeException ex) {
            log.error("Maintenance recovery failed", ex);
        }
    }

    @Transactional
    public int failStale() {
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        int recovered = 0;

        List<Scan> stale = new java.util.ArrayList<>();
        stale.addAll(scans.findRunningStartedBefore(now.minusMinutes(20)));
        stale.addAll(scans.findByStatusAndCreatedAtBefore(Scan.PENDING, now.minusDays(1)));
        List<Long> staleIds = new java.util.ArrayList<>();
        for (Scan scan : stale) {
            if (!Scan.RUNNING.equals(scan.getStatus()) && !Scan.PENDING.equals(scan.getStatus())) {
                continue;
            }
            scan.setStatus(Scan.FAILED);
            scan.setErrorMessage("Scan expired or its worker stopped. Start a new scan.");
            scan.setCompletedAt(now);
            staleIds.add(scan.getId());
            runs.findByScanId(scan.getId()).ifPresent(run -> {
                if (ScheduledRun.PENDING.equals(run.getStatus()) || ScheduledRun.RUNNING.equals(run.getStatus())) {
                    run.setStatus(ScheduledRun.FAILED);
                    run.setDeliveryStatus(ScheduledRun.DELIVERY_SKIPPED);
                    run.setCompletedAt(now);
                    run.setErrorMessage("The associated scan expired. Review worker availability.");
                }
            });
            recovered++;
        }
        if (!staleIds.isEmpty()) {
            weeklyDeliveries.failForScans(staleIds,
                    "The associated scan expired. Review worker availability.");
        }

        for (ScheduledRun run : runs.findInterrupted(now.minusMinutes(20))) {
            if (!ScheduledRun.PENDING.equals(run.getStatus()) && !ScheduledRun.RUNNING.equals(run.getStatus())) {
                continue;
            }
            run.setStatus(ScheduledRun.FAILED);
            run.setDeliveryStatus(ScheduledRun.DELIVERY_SKIPPED);
            run.setCompletedAt(now);
            run.setErrorMessage("The worker stopped before finalizing this scheduled run. No email retry was attempted.");
        }

        for (ScheduledRun run : runs.findByStatusInAndDeliveryStatus(
                List.of(ScheduledRun.COMPLETED, ScheduledRun.FAILED), ScheduledRun.DELIVERY_PENDING)) {
            if (run.getCompletedAt() != null && run.getCompletedAt().isBefore(now.minusMinutes(20))) {
                run.setDeliveryStatus(ScheduledRun.DELIVERY_FAILED);
                run.setErrorMessage("Email delivery could not be confirmed after worker interruption. "
                        + "No retry was attempted.");
            }
        }

        for (WeeklyDelivery delivery : weeklyDeliveries.findUnconfirmedBefore(now.minusMinutes(20))) {
            delivery.setStatus("failed");
            delivery.setErrorMessage("Weekly delivery could not be confirmed after worker interruption. "
                    + "No retry was attempted.");
        }
        return recovered;
    }
}
