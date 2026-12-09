package com.cloudledger.costdetective.model;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.CreationTimestamp;

import java.time.OffsetDateTime;

/** One dispatched occurrence of an account automation schedule. */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "scheduled_runs")
public class ScheduledRun {

    public static final String PENDING = "pending";
    public static final String RUNNING = "running";
    public static final String COMPLETED = "completed";
    public static final String FAILED = "failed";
    public static final String SKIPPED = "skipped";

    public static final String DELIVERY_NOT_REQUESTED = "not_requested";
    public static final String DELIVERY_PENDING = "pending";
    public static final String DELIVERY_SENT = "sent";
    public static final String DELIVERY_FAILED = "failed";
    public static final String DELIVERY_SKIPPED = "skipped";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "account_id", nullable = false)
    private Long accountId;

    @Column(name = "scan_id", unique = true)
    private Long scanId;

    @Column(name = "scheduled_for", nullable = false)
    private OffsetDateTime scheduledFor;

    @Column(name = "configuration_revision", nullable = false)
    private Integer configurationRevision;

    @Column(name = "role_arn", nullable = false, length = 2048)
    private String roleArn;

    @Column(nullable = false, length = 16)
    private String status = PENDING;

    @Column(name = "delivery_status", nullable = false, length = 16)
    private String deliveryStatus = DELIVERY_NOT_REQUESTED;

    @Column(name = "error_message", columnDefinition = "text")
    private String errorMessage;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    @Column(name = "completed_at")
    private OffsetDateTime completedAt;
}
