package com.cloudledger.costdetective.dto;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;

public final class AutomationDtos {

    private AutomationDtos() {
    }

    public record PreferencesUpdateRequest(
            @NotNull Boolean enabled,
            @NotBlank @Pattern(regexp = "daily|weekly", message = "must be daily or weekly") String cadence,
            @NotNull @Min(0) @Max(6) Integer weekday,
            @NotNull @Min(0) @Max(23) Integer hourUtc,
            @NotNull Boolean emailReports,
            @DecimalMin("0.01") @DecimalMax("1000000000")
            @Digits(integer = 10, fraction = 2) BigDecimal budgetMonthly,
            @NotNull @Pattern(regexp = "^[A-Z]{3}$", message = "must be an ISO 4217 currency code") String budgetCurrency,
            @NotNull @DecimalMin("1") @DecimalMax("1000")
            @Digits(integer = 5, fraction = 2) BigDecimal changePercent,
            @NotNull @DecimalMin("0.01") @DecimalMax("1000000000")
            @Digits(integer = 10, fraction = 2) BigDecimal minimumChange,
            @NotNull @Min(0) Integer expectedRevision) {

        /** Pydantic supplied defaults for optional fields; the API contract is unchanged. */
        public PreferencesUpdateRequest {
            if (enabled == null) {
                enabled = false;
            }
            if (cadence == null) {
                cadence = "weekly";
            }
            if (weekday == null) {
                weekday = 0;
            }
            if (hourUtc == null) {
                hourUtc = 9;
            }
            if (emailReports == null) {
                emailReports = false;
            }
            if (budgetCurrency == null) {
                budgetCurrency = "USD";
            }
            if (changePercent == null) {
                changePercent = new BigDecimal("20.00");
            }
            if (minimumChange == null) {
                minimumChange = new BigDecimal("10.00");
            }
        }
    }

    public record PreferencesResponse(
            Long accountId,
            boolean enabled,
            String cadence,
            int weekday,
            int hourUtc,
            boolean emailReports,
            BigDecimal budgetMonthly,
            String budgetCurrency,
            BigDecimal changePercent,
            BigDecimal minimumChange,
            int revision,
            OffsetDateTime nextRunAt,
            OffsetDateTime lastDispatchedAt,
            boolean emailAvailable) {
    }

    public record RunResponse(
            Long id,
            Long scanId,
            OffsetDateTime scheduledFor,
            String status,
            String deliveryStatus,
            String errorMessage,
            OffsetDateTime completedAt) {
    }

    public record RunHistoryResponse(List<RunResponse> items, long total, int limit, int offset) {
    }
}
