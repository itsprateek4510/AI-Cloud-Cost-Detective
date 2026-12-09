package com.cloudledger.costdetective.model;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "scans")
public class Scan {

    public static final String PENDING = "pending";
    public static final String RUNNING = "running";
    public static final String COMPLETED = "completed";
    public static final String FAILED = "failed";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "account_id", nullable = false)
    private Long accountId;

    @Column(nullable = false, length = 16)
    private String status = PENDING;

    @Column(nullable = false)
    private Integer progress = 0;

    @Column(name = "savings_monthly", nullable = false, precision = 14, scale = 2)
    private BigDecimal savingsMonthly = new BigDecimal("0.00");

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "skipped_checks", nullable = false)
    private List<Map<String, Object>> skippedChecks = new ArrayList<>();

    @Column(name = "started_at")
    private OffsetDateTime startedAt;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    @Column(name = "completed_at")
    private OffsetDateTime completedAt;

    @Column(name = "error_message", columnDefinition = "text")
    private String errorMessage;

    public static Scan pending(Long accountId) {
        Scan scan = new Scan();
        scan.setAccountId(accountId);
        return scan;
    }
}
