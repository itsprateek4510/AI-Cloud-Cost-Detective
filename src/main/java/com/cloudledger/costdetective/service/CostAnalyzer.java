package com.cloudledger.costdetective.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Pure billing review logic. Kept free of Spring and AWS so it is fully unit
 * testable and deterministic.
 */
public final class CostAnalyzer {

    private static final Pattern CURRENCY = Pattern.compile("[A-Z]{3}");
    private static final Pattern MONTH = Pattern.compile("\\d{4}-(0[1-9]|1[0-2])");

    private CostAnalyzer() {
    }

    public record Alert(String code, String title, String detail) {
    }

    public record Driver(String service, BigDecimal changeAmount) {
    }

    public record CostReview(
            boolean available,
            String reason,
            String currency,
            String latestMonth,
            String previousMonth,
            BigDecimal latestTotal,
            BigDecimal previousTotal,
            BigDecimal changeAmount,
            BigDecimal changePercent,
            String budgetStatus,
            BigDecimal budgetMonthly,
            List<Alert> alerts,
            List<Driver> drivers) {
    }

    @SuppressWarnings("unchecked")
    public static CostReview analyze(Map<String, Object> costs, BigDecimal budget, String budgetCurrency,
                                     BigDecimal changePercent, BigDecimal minimumChange) {
        if (!Boolean.TRUE.equals(costs.get("available"))) {
            return unavailable("cost_unavailable");
        }
        if (Boolean.TRUE.equals(costs.get("stale"))) {
            return unavailable("stale_cost_data");
        }
        if (Boolean.TRUE.equals(costs.get("estimated"))) {
            return unavailable("estimated_billing");
        }
        List<String> months = new ArrayList<>();
        if (costs.get("months") instanceof List<?> rawMonths) {
            rawMonths.forEach(month -> months.add(String.valueOf(month)));
        }
        Collections.sort(months);
        Map<String, Object> totals = costs.get("monthly_totals") instanceof Map<?, ?> map
                ? (Map<String, Object>) map : Map.of();
        if (months.size() < 2 || !totals.containsKey(months.get(months.size() - 2))
                || !totals.containsKey(months.get(months.size() - 1))) {
            return unavailable("insufficient_data");
        }

        try {
            String currency = String.valueOf(costs.get("currency"));
            if (!CURRENCY.matcher(currency).matches()
                    || months.stream().anyMatch(month -> !MONTH.matcher(month).matches())) {
                return unavailable("invalid_cost_data");
            }
            String previousMonth = months.get(months.size() - 2);
            String latestMonth = months.get(months.size() - 1);
            BigDecimal previous = amount(totals.get(previousMonth));
            BigDecimal latest = amount(totals.get(latestMonth));
            BigDecimal delta = latest.subtract(previous);
            BigDecimal percent = previous.signum() > 0
                    ? delta.multiply(BigDecimal.valueOf(100)).divide(previous, 2, RoundingMode.HALF_EVEN)
                    : null;

            List<Alert> alerts = new ArrayList<>();
            String budgetStatus = "not_set";
            if (budget != null) {
                if (!budgetCurrency.equals(currency)) {
                    budgetStatus = "currency_mismatch";
                } else if (cents(latest).compareTo(budget) > 0) {
                    budgetStatus = "exceeded";
                    alerts.add(new Alert("budget_exceeded", "Completed month exceeded your budget",
                            latestMonth + ": " + currency + " " + latest.setScale(2, RoundingMode.HALF_EVEN)
                                    + " against a " + currency + " " + budget.setScale(2, RoundingMode.HALF_EVEN)
                                    + " budget. This is not a current-month forecast."));
                } else {
                    budgetStatus = "within_budget";
                }
            }
            if (latest.signum() > 0 && delta.compareTo(minimumChange) >= 0
                    && (previous.signum() <= 0
                    || delta.multiply(BigDecimal.valueOf(100)).divide(previous, 2, RoundingMode.HALF_EVEN)
                    .compareTo(changePercent) >= 0)) {
                alerts.add(new Alert(
                        previous.signum() <= 0 ? "new_spend" : "spend_increase",
                        previous.signum() <= 0 ? "Spend increased from a zero/credit baseline"
                                : "Month-over-month spend increase",
                        currency + " " + delta.setScale(2, RoundingMode.HALF_EVEN) + " more than " + previousMonth + ". "
                                + (percent == null ? "Percentage is undefined for a nonpositive baseline."
                                : "Increase: " + percent.setScale(2, RoundingMode.HALF_EVEN) + "%.")));
            }

            List<Driver> drivers = new ArrayList<>();
            if (costs.get("services") instanceof List<?> rawServices) {
                for (Object raw : rawServices) {
                    Map<String, Object> service = (Map<String, Object>) raw;
                    Map<String, Object> values = (Map<String, Object>) service.get("amounts");
                    BigDecimal difference = amount(values.getOrDefault(latestMonth, "0"))
                            .subtract(amount(values.getOrDefault(previousMonth, "0")));
                    if (difference.compareTo(new BigDecimal("0.01")) >= 0) {
                        drivers.add(new Driver(String.valueOf(service.get("service")),
                                difference.setScale(2, RoundingMode.HALF_EVEN)));
                    }
                }
            }
            drivers.sort((left, right) -> {
                int byAmount = right.changeAmount().compareTo(left.changeAmount());
                return byAmount != 0 ? byAmount : left.service().compareTo(right.service());
            });
            if (drivers.size() > 5) {
                drivers = new ArrayList<>(drivers.subList(0, 5));
            }

            return new CostReview(true, null, currency, latestMonth, previousMonth,
                    cents(latest), cents(previous), cents(delta), percent, budgetStatus, budget,
                    alerts, drivers);
        } catch (RuntimeException ex) {
            return unavailable("invalid_cost_data");
        }
    }

    private static CostReview unavailable(String reason) {
        return new CostReview(false, reason, null, null, null, null, null, null, null,
                "not_set", null, List.of(), List.of());
    }

    static BigDecimal amount(Object value) {
        BigDecimal result = new BigDecimal(String.valueOf(value));
        if (!Double.isFinite(result.doubleValue())) {
            throw new IllegalArgumentException("Invalid billing amount");
        }
        return result;
    }

    static BigDecimal cents(BigDecimal value) {
        BigDecimal rounded = value.setScale(2, RoundingMode.HALF_EVEN);
        return rounded.signum() == 0 ? rounded.abs() : rounded;
    }

    public static Map<String, Object> toMap(CostReview review) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("available", review.available());
        map.put("reason", review.reason());
        map.put("currency", review.currency());
        map.put("latest_month", review.latestMonth());
        map.put("previous_month", review.previousMonth());
        map.put("latest_total", review.latestTotal());
        map.put("previous_total", review.previousTotal());
        map.put("change_amount", review.changeAmount());
        map.put("change_percent", review.changePercent());
        map.put("budget_status", review.budgetStatus());
        map.put("budget_monthly", review.budgetMonthly());
        map.put("alerts", review.alerts());
        map.put("drivers", review.drivers());
        return map;
    }
}
