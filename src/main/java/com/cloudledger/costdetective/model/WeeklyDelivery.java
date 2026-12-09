package com.cloudledger.costdetective.model;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.OffsetDateTime;

/**
 * Legacy deduplicated weekly delivery record. Retained for schema compatibility;
 * the customer-facing feature is AccountAutomation.
 */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "weekly_deliveries")
public class WeeklyDelivery {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "account_id", nullable = false)
    private Long accountId;

    @Column(name = "scan_id", nullable = false, unique = true)
    private Long scanId;

    @Column(name = "week_start", nullable = false)
    private java.time.LocalDate weekStart;

    @Column(nullable = false, length = 16)
    private String channel;

    @Column(nullable = false, length = 16)
    private String status = "pending";

    @Column(name = "error_message", columnDefinition = "text")
    private String errorMessage;

    @Column(name = "sent_at")
    private OffsetDateTime sentAt;
}
