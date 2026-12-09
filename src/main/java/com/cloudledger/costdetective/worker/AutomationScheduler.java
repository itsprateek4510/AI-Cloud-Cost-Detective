package com.cloudledger.costdetective.worker;

import com.cloudledger.costdetective.service.AutomationService;
import com.cloudledger.costdetective.service.DeliveryService;
import com.cloudledger.costdetective.service.WeeklyDeliveryService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;

/** Dispatches due schedules and pending report deliveries on every instance. */
@Slf4j
@Component
@ConditionalOnProperty(prefix = "app.workers", name = "enabled", havingValue = "true", matchIfMissing = true)
public class AutomationScheduler {

    private final AutomationService automationService;
    private final DeliveryService deliveryService;
    private final WeeklyDeliveryService weeklyDeliveryService;

    public AutomationScheduler(AutomationService automationService, DeliveryService deliveryService,
                               WeeklyDeliveryService weeklyDeliveryService) {
        this.automationService = automationService;
        this.deliveryService = deliveryService;
        this.weeklyDeliveryService = weeklyDeliveryService;
    }

    @Scheduled(fixedDelayString = "${app.automation.dispatch-interval-ms:15000}")
    public void dispatchSchedules() {
        try {
            int dispatched = automationService.dispatchDue();
            if (dispatched > 0) {
                log.info("Dispatched {} scheduled scans", dispatched);
            }
        } catch (RuntimeException ex) {
            log.error("Schedule dispatch failed", ex);
        }
    }

    @Scheduled(fixedDelayString = "${app.delivery.dispatch-interval-ms:30000}")
    public void dispatchDeliveries() {
        try {
            int sent = deliveryService.dispatchPending();
            if (sent > 0) {
                log.info("Delivered {} scheduled reports", sent);
            }
        } catch (RuntimeException ex) {
            log.error("Delivery dispatch failed", ex);
        }
    }

    /** Legacy weekly dispatch runs once in the configured UTC minute. */
    @Scheduled(cron = "0 * * * * *", zone = "UTC")
    public void dispatchWeeklyReports() {
        try {
            OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
            if (weeklyDeliveryService.isDispatchTime(now)) {
                int created = weeklyDeliveryService.dispatchWeekly(now);
                if (created > 0) {
                    log.info("Queued {} weekly report scans", created);
                }
            }
        } catch (RuntimeException ex) {
            log.error("Weekly dispatch failed", ex);
        }
    }

    /** Sends legacy weekly reports once their scans reach a terminal state. */
    @Scheduled(fixedDelayString = "${app.delivery.dispatch-interval-ms:30000}")
    public void dispatchWeeklyDeliveries() {
        try {
            int sent = weeklyDeliveryService.deliverPending();
            if (sent > 0) {
                log.info("Delivered {} weekly reports", sent);
            }
        } catch (RuntimeException ex) {
            log.error("Weekly delivery dispatch failed", ex);
        }
    }
}
