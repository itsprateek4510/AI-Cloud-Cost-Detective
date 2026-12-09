package com.cloudledger.costdetective.service;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class CostAnalyzerTest {

    private static Map<String, Object> costs(String previous, String latest) {
        Map<String, Object> costs = new LinkedHashMap<>();
        costs.put("available", true);
        costs.put("currency", "USD");
        costs.put("months", List.of("2026-10", "2026-11"));
        costs.put("monthly_totals", Map.of("2026-10", previous, "2026-11", latest));
        costs.put("services", List.of());
        return costs;
    }

    private static CostAnalyzer.CostReview analyze(Map<String, Object> costs) {
        return CostAnalyzer.analyze(costs, null, "USD", new BigDecimal("20.00"), new BigDecimal("10.00"));
    }

    @Test
    void flagsABudgetOverrun() {
        CostAnalyzer.CostReview review = CostAnalyzer.analyze(costs("100.00", "150.00"),
                new BigDecimal("120.00"), "USD", new BigDecimal("20.00"), new BigDecimal("10.00"));

        assertThat(review.available()).isTrue();
        assertThat(review.budgetStatus()).isEqualTo("exceeded");
        assertThat(review.alerts()).extracting(CostAnalyzer.Alert::code).contains("budget_exceeded");
    }

    @Test
    void reportsCurrencyMismatchWithoutComparing() {
        CostAnalyzer.CostReview review = CostAnalyzer.analyze(costs("100.00", "150.00"),
                new BigDecimal("120.00"), "EUR", new BigDecimal("20.00"), new BigDecimal("10.00"));

        assertThat(review.budgetStatus()).isEqualTo("currency_mismatch");
        assertThat(review.alerts()).extracting(CostAnalyzer.Alert::code).doesNotContain("budget_exceeded");
    }

    @Test
    void reportsWithinBudget() {
        CostAnalyzer.CostReview review = CostAnalyzer.analyze(costs("100.00", "110.00"),
                new BigDecimal("120.00"), "USD", new BigDecimal("20.00"), new BigDecimal("10.00"));

        assertThat(review.budgetStatus()).isEqualTo("within_budget");
    }

    @Test
    void flagsSpendIncreaseAboveBothThresholds() {
        CostAnalyzer.CostReview review = analyze(costs("100.00", "130.00"));

        assertThat(review.changeAmount()).isEqualByComparingTo("30.00");
        assertThat(review.changePercent()).isEqualByComparingTo("30.00");
        assertThat(review.alerts()).extracting(CostAnalyzer.Alert::code).contains("spend_increase");
    }

    @Test
    void doesNotFlagAnIncreaseBelowTheMinimumAbsoluteChange() {
        CostAnalyzer.CostReview review = analyze(costs("100.00", "109.00"));

        assertThat(review.alerts()).extracting(CostAnalyzer.Alert::code).doesNotContain("spend_increase");
    }

    @Test
    void doesNotFlagAnIncreaseBelowThePercentageThreshold() {
        CostAnalyzer.CostReview review = analyze(costs("100.00", "115.00"));

        assertThat(review.alerts()).extracting(CostAnalyzer.Alert::code).doesNotContain("spend_increase");
    }

    @Test
    void flagsNewSpendFromANonpositiveBaseline() {
        CostAnalyzer.CostReview review = analyze(costs("0.00", "25.00"));

        assertThat(review.changePercent()).isNull();
        assertThat(review.alerts()).extracting(CostAnalyzer.Alert::code).contains("new_spend");
    }

    @Test
    void sortsAndLimitsDrivers() {
        Map<String, Object> costs = costs("100.00", "180.00");
        costs.put("services", List.of(
                service("EC2", "20.00", "50.00"),
                service("S3", "10.00", "45.00"),
                service("RDS", "5.00", "5.50"),
                service("Lambda", "0.00", "12.00"),
                service("EBS", "3.00", "9.00"),
                service("NAT", "8.00", "11.00")));

        CostAnalyzer.CostReview review = analyze(costs);

        assertThat(review.drivers()).hasSize(5);
        assertThat(review.drivers()).extracting(CostAnalyzer.Driver::service)
                .containsExactly("S3", "EC2", "Lambda", "EBS", "NAT");
        assertThat(review.drivers().get(0).changeAmount()).isEqualByComparingTo("35.00");
    }

    @Test
    void ignoresServiceAmountsThatDidNotIncrease() {
        Map<String, Object> costs = costs("100.00", "100.00");
        costs.put("services", List.of(service("EC2", "50.00", "40.00")));

        assertThat(analyze(costs).drivers()).isEmpty();
    }

    @Test
    void returnsStaleAndEstimatedReasons() {
        Map<String, Object> stale = costs("100.00", "110.00");
        stale.put("stale", true);
        assertThat(analyze(stale).reason()).isEqualTo("stale_cost_data");

        Map<String, Object> estimated = costs("100.00", "110.00");
        estimated.put("estimated", true);
        assertThat(analyze(estimated).reason()).isEqualTo("estimated_billing");

        Map<String, Object> unavailable = costs("100.00", "110.00");
        unavailable.put("available", false);
        assertThat(analyze(unavailable).reason()).isEqualTo("cost_unavailable");
    }

    @Test
    void returnsInsufficientDataForASingleMonth() {
        Map<String, Object> costs = costs("100.00", "110.00");
        costs.put("months", List.of("2026-11"));

        assertThat(analyze(costs).reason()).isEqualTo("insufficient_data");
    }

    @Test
    void rejectsInvalidCurrencyAndMonths() {
        Map<String, Object> costs = costs("100.00", "110.00");
        costs.put("currency", "usd");

        assertThat(analyze(costs).reason()).isEqualTo("invalid_cost_data");
    }

    @Test
    void rejectsNonNumericTotals() {
        Map<String, Object> costs = costs("100.00", "not-a-number");

        assertThat(analyze(costs).reason()).isEqualTo("invalid_cost_data");
    }

    private static Map<String, Object> service(String name, String previous, String latest) {
        return Map.of("service", name,
                "amounts", Map.of("2026-10", previous, "2026-11", latest));
    }
}
