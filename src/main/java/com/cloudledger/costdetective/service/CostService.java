package com.cloudledger.costdetective.service;

import com.cloudledger.costdetective.aws.AwsSessionService;
import com.cloudledger.costdetective.config.AppProperties;
import com.cloudledger.costdetective.exception.ApiException;
import com.cloudledger.costdetective.model.AwsAccount;
import com.cloudledger.costdetective.model.CostCache;
import com.cloudledger.costdetective.repository.AwsAccountRepository;
import com.cloudledger.costdetective.repository.CostCacheRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import software.amazon.awssdk.services.costexplorer.CostExplorerClient;
import software.amazon.awssdk.services.costexplorer.model.*;
import software.amazon.awssdk.auth.credentials.AwsCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.*;

/**
 * Cost Explorer is billed per request, so successful windows are cached and
 * failures never masquerade as zero spend.
 */
@Slf4j
@Service
public class CostService {

    private final AwsAccountRepository accounts;
    private final CostCacheRepository cache;
    private final AwsSessionService aws;
    private final AppProperties properties;

    public CostService(AwsAccountRepository accounts, CostCacheRepository cache,
                       AwsSessionService aws, AppProperties properties) {
        this.accounts = accounts;
        this.cache = cache;
        this.aws = aws;
        this.properties = properties;
    }

    @Transactional
    public Map<String, Object> getCostData(Long accountId, Long userId) {
        accounts.findByIdAndUserId(accountId, userId)
                .orElseThrow(() -> ApiException.notFound("Account not found"));
        return getCostData(accountId);
    }

    @Transactional
    public Map<String, Object> getCostData(Long accountId) {
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        AwsAccount account = accounts.lockById(accountId)
                .orElseThrow(() -> ApiException.notFound("Account not found"));
        if (!account.isVerified()) {
            throw ApiException.conflict("Verify the AWS account before loading cost history");
        }
        String[] window = costWindow(now.toInstant());
        String start = window[0];
        String end = window[1];

        CostCache cached = cache.lockByAccountId(accountId).orElse(null);
        boolean sameWindow = cached != null
                && Objects.equals(cached.getRoleArn(), account.getRoleArn())
                && start.equals(cached.getContent().get("window_start"))
                && end.equals(cached.getContent().get("window_end"));
        if (sameWindow && cached.getExpiresAt().isAfter(now)) {
            Map<String, Object> result = new LinkedHashMap<>(cached.getContent());
            result.put("cached", true);
            return result;
        }

        Map<String, Object> content;
        int ttl;
        try {
            AwsCredentials credentials = aws.assumeRole(account.getRoleArn(), account.getExternalId());
            content = fetchSpend(credentials, account.getRoleArn().split(":")[4], now.toInstant());
            ttl = properties.getCostCacheTtlSeconds();
        } catch (RuntimeException ex) {
            boolean denied = com.cloudledger.costdetective.rules.AwsErrors.isAccessDenied(ex);
            content = new LinkedHashMap<>();
            if (sameWindow && cached.getContent().get("services") instanceof List<?> list && !list.isEmpty()) {
                content.putAll(cached.getContent());
            } else {
                content.put("months", List.of());
                content.put("services", List.of());
                content.put("total", null);
                content.put("currency", "USD");
            }
            content.put("available", false);
            content.put("stale", content.get("services") instanceof List<?> services && !services.isEmpty());
            content.put("reason", denied ? "access_denied" : "aws_error");
            content.put("window_start", start);
            content.put("window_end", end);
            ttl = 300;
            log.info("Cost Explorer unavailable for account {}: {}", accountId, ex.getClass().getSimpleName());
        }

        CostCache row = cached == null ? new CostCache() : cached;
        if (row.getAccountId() == null) {
            row.setAccountId(accountId);
        }
        row.setRoleArn(account.getRoleArn());
        row.setContent(content);
        row.setExpiresAt(now.plusSeconds(ttl));
        cache.save(row);

        Map<String, Object> result = new LinkedHashMap<>(content);
        result.put("cached", false);
        return result;
    }

    static String[] costWindow(Instant now) {
        YearMonth current = YearMonth.from(now.atZone(ZoneOffset.UTC));
        YearMonth start = current.minusMonths(3);
        return new String[]{start.atDay(1).toString(), current.atDay(1).toString(),
                start.toString(), start.plusMonths(1).toString(), start.plusMonths(2).toString()};
    }

    Map<String, Object> fetchSpend(AwsCredentials credentials, String awsAccountId, Instant now) {
        if (awsAccountId == null || !awsAccountId.matches("[0-9]{12}")) {
            throw new IllegalArgumentException("Invalid AWS account identifier");
        }
        String[] window = costWindow(now);
        String start = window[0];
        String end = window[1];
        List<String> months = List.of(window[2], window[3], window[4]);

        Map<String, Map<String, BigDecimal>> services = new LinkedHashMap<>();
        Set<String> currencies = new HashSet<>();
        Set<String> seenTokens = new HashSet<>();
        boolean estimated = false;
        String token = null;

        try (CostExplorerClient client = CostExplorerClient.builder()
                .region(software.amazon.awssdk.regions.Region.US_EAST_1)
                .overrideConfiguration(aws.overrideConfiguration())
                .credentialsProvider(StaticCredentialsProvider.create(credentials))
                .build()) {
            do {
                GetCostAndUsageRequest.Builder request = GetCostAndUsageRequest.builder()
                        .timePeriod(DateInterval.builder().start(start).end(end).build())
                        .granularity(Granularity.MONTHLY)
                        .metrics("UnblendedCost")
                        .groupBy(GroupDefinition.builder().type(GroupDefinitionType.DIMENSION).key("SERVICE").build())
                        .filter(Expression.builder()
                                .dimensions(dimensions -> dimensions.key("LINKED_ACCOUNT").values(awsAccountId))
                                .build());
                if (token != null) {
                    request.nextPageToken(token);
                }
                GetCostAndUsageResponse response = client.getCostAndUsage(request.build());
                for (ResultByTime period : response.resultsByTime()) {
                    String month = period.timePeriod().start().substring(0, 7);
                    if (!months.contains(month)) {
                        throw new IllegalArgumentException("Cost Explorer returned an unexpected month");
                    }
                    estimated = estimated || Boolean.TRUE.equals(period.estimated());
                    for (Group group : period.groups()) {
                        String service = group.keys().isEmpty() ? "Unknown" : group.keys().get(0);
                        MetricValue metric = group.metrics().get("UnblendedCost");
                        if (metric == null || metric.amount() == null || metric.unit() == null
                                || !metric.unit().matches("[A-Z]{3}")) {
                            throw new IllegalArgumentException("Invalid cost amount or currency");
                        }
                        BigDecimal amount = new BigDecimal(metric.amount());
                        if (!Double.isFinite(amount.doubleValue())) {
                            throw new IllegalArgumentException("Invalid cost amount");
                        }
                        currencies.add(metric.unit());
                        services.computeIfAbsent(service, key -> {
                            Map<String, BigDecimal> values = new LinkedHashMap<>();
                            months.forEach(monthKey -> values.put(monthKey, BigDecimal.ZERO));
                            return values;
                        }).merge(month, amount, BigDecimal::add);
                    }
                }
                token = response.nextPageToken();
                if (token != null && !token.isBlank()) {
                    if (!seenTokens.add(token)) {
                        throw new IllegalArgumentException("Cost Explorer repeated a page token");
                    }
                } else {
                    token = null;
                }
            } while (token != null);
        }
        if (currencies.size() > 1) {
            throw new IllegalArgumentException("Mixed currencies cannot be combined");
        }

        List<Map<String, Object>> rows = new ArrayList<>();
        for (Map.Entry<String, Map<String, BigDecimal>> entry : services.entrySet()) {
            Map<String, String> amounts = new LinkedHashMap<>();
            BigDecimal total = BigDecimal.ZERO;
            for (String month : months) {
                BigDecimal amount = entry.getValue().getOrDefault(month, BigDecimal.ZERO);
                amounts.put(month, amount.toPlainString());
                total = total.add(amount);
            }
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("service", entry.getKey());
            row.put("amounts", amounts);
            row.put("total", total.toPlainString());
            rows.add(row);
        }
        rows.sort((left, right) -> {
            int byTotal = new BigDecimal((String) right.get("total"))
                    .compareTo(new BigDecimal((String) left.get("total")));
            return byTotal != 0 ? byTotal : ((String) left.get("service")).compareTo((String) right.get("service"));
        });

        Map<String, String> monthlyTotals = new LinkedHashMap<>();
        for (String month : months) {
            BigDecimal total = services.values().stream()
                    .map(values -> values.getOrDefault(month, BigDecimal.ZERO))
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            monthlyTotals.put(month, total.toPlainString());
        }
        BigDecimal grandTotal = services.values().stream()
                .flatMap(values -> values.values().stream())
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        Map<String, Object> content = new LinkedHashMap<>();
        content.put("available", true);
        content.put("stale", false);
        content.put("reason", null);
        content.put("window_start", start);
        content.put("window_end", end);
        content.put("months", months);
        content.put("services", rows);
        content.put("currency", currencies.stream().findFirst().orElse("USD"));
        content.put("estimated", estimated);
        content.put("monthly_totals", monthlyTotals);
        content.put("total", grandTotal.toPlainString());
        content.put("fetched_at", now.toString());
        return content;
    }
}
