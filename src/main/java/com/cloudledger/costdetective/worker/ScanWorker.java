package com.cloudledger.costdetective.worker;

import com.cloudledger.costdetective.config.AppProperties;
import com.cloudledger.costdetective.service.ScanExecutionService;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Durable, horizontally scalable scan worker. Instances claim queued scans with
 * SELECT ... FOR UPDATE SKIP LOCKED, so adding replicas adds throughput without
 * duplicate work. The heartbeat feeds readiness probes.
 */
@Slf4j
@Component
@ConditionalOnProperty(prefix = "app.workers", name = "enabled", havingValue = "true", matchIfMissing = true)
public class ScanWorker {

    private final ScanExecutionService execution;
    private final ExecutorService executor;
    private final int capacity;
    private final AtomicInteger inFlight = new AtomicInteger();
    private volatile Instant lastHeartbeat = Instant.now();

    public ScanWorker(ScanExecutionService execution, AppProperties properties) {
        this.execution = execution;
        this.capacity = Math.max(1, properties.getScan().getWorkers());
        this.executor = Executors.newFixedThreadPool(capacity, runnable -> {
            Thread thread = new Thread(runnable);
            thread.setName("scan-worker-" + thread.threadId());
            thread.setDaemon(true);
            return thread;
        });
    }

    @Scheduled(fixedDelayString = "${app.scan.poll-interval-ms:1500}")
    public void poll() {
        lastHeartbeat = Instant.now();
        int free = capacity - inFlight.get();
        for (int i = 0; i < free; i++) {
            Long scanId;
            try {
                scanId = execution.claimNext();
            } catch (RuntimeException ex) {
                log.error("Unable to claim a queued scan", ex);
                return;
            }
            if (scanId == null) {
                return;
            }
            inFlight.incrementAndGet();
            executor.submit(() -> {
                try {
                    execution.execute(scanId);
                } catch (RuntimeException ex) {
                    log.error("Unhandled scan worker error for {}", scanId, ex);
                } finally {
                    inFlight.decrementAndGet();
                }
            });
        }
    }

    public boolean isHealthy() {
        return lastHeartbeat.isAfter(Instant.now().minusSeconds(90));
    }

    @PreDestroy
    void shutdown() {
        executor.shutdownNow();
    }
}
