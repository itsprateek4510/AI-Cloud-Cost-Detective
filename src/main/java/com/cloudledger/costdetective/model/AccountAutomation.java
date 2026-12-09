package com.cloudledger.costdetective.model;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

/** Customer-controlled scan schedule and billing review preferences. */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "account_automation")
public class AccountAutomation {

    @Id
    @Column(name = "account_id", nullable = false)
    private Long accountId;

    @Column(nullable = false)
    private Boolean enabled = false;

    @Column(nullable = false, length = 8)
    private String cadence = "weekly";

    @Column(nullable = false)
    private Integer weekday = 0;

    @Column(name = "hour_utc", nullable = false)
    private Integer hourUtc = 9;

    @Column(name = "email_reports", nullable = false)
    private Boolean emailReports = false;

    @Column(name = "budget_monthly", precision = 14, scale = 2)
    private BigDecimal budgetMonthly;

    @Column(name = "budget_currency", nullable = false, length = 3)
    private String budgetCurrency = "USD";

    @Column(name = "change_percent", nullable = false, precision = 7, scale = 2)
    private BigDecimal changePercent = new BigDecimal("20.00");

    @Column(name = "minimum_change", nullable = false, precision = 14, scale = 2)
    private BigDecimal minimumChange = new BigDecimal("10.00");

    @Column(nullable = false)
    private Integer revision = 1;

    @Column(name = "next_run_at")
    private OffsetDateTime nextRunAt;

    @Column(name = "last_dispatched_at")
    private OffsetDateTime lastDispatchedAt;

    public AccountAutomation(Long accountId) {
        this.accountId = accountId;
    }
}
