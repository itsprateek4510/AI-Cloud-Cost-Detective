package com.cloudledger.costdetective.controller;

import com.cloudledger.costdetective.worker.ScanWorker;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

@RestController
public class HealthController {

    private final JdbcTemplate jdbcTemplate;
    private final ObjectProvider<ScanWorker> scanWorker;

    public HealthController(JdbcTemplate jdbcTemplate, ObjectProvider<ScanWorker> scanWorker) {
        this.jdbcTemplate = jdbcTemplate;
        this.scanWorker = scanWorker;
    }

    @GetMapping("/health")
    public Map<String, String> health() {
        return Map.of("status", "ok");
    }

    /**
     * The scan queue lives in PostgreSQL, so "queue" is healthy whenever the
     * database is reachable and a worker heartbeat is recent.
     */
    @GetMapping("/ready")
    public ResponseEntity<Map<String, Object>> ready() {
        Map<String, Object> checks = new LinkedHashMap<>();
        boolean database;
        try {
            jdbcTemplate.queryForObject("SELECT 1", Integer.class);
            database = true;
        } catch (RuntimeException ex) {
            database = false;
        }
        ScanWorker workerBean = scanWorker.getIfAvailable();
        boolean worker = workerBean == null || workerBean.isHealthy();
        checks.put("database", database);
        checks.put("queue", database);
        checks.put("worker", worker);
        boolean ready = database && worker;
        return ResponseEntity.status(ready ? HttpStatus.OK : HttpStatus.SERVICE_UNAVAILABLE)
                .header("Cache-Control", "no-store")
                .body(Map.of("status", ready ? "ready" : "unavailable", "checks", checks));
    }
}
