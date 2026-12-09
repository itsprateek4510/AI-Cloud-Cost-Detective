package com.cloudledger.costdetective.config;

import jakarta.annotation.PostConstruct;
import lombok.Data;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.net.URI;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * All runtime configuration is bound here so the rest of the code never reads
 * environment variables directly.
 */
@Data
@Slf4j
@ConfigurationProperties(prefix = "app")
public class AppProperties {

    /** HMAC signing key for access tokens. Must be at least 32 characters. */
    private String jwtSecret = "";
    private String googleClientId = "";
    private String googleClientSecret = "";
    private String geminiApiKey = "";
    private String geminiModel = "";
    private String appBaseUrl = "http://localhost:8080";
    private String frontendOrigin = "http://localhost:5173";
    private String awsRegion = "us-east-1";
    private String priceTable = "classpath:prices.json";
    private int costCacheTtlSeconds = 86400;
    private String deliveryChannel = "none";
    private String deliveryUserIds = "";
    private String slackWebhookUrl = "";
    private boolean devAuthEnabled = false;
    private String pilotAllowedEmails = "";
    private Smtp smtp = new Smtp();
    private Scan scan = new Scan();
    private Automation automation = new Automation();
    private Delivery delivery = new Delivery();
    private Maintenance maintenance = new Maintenance();
    private Workers workers = new Workers();
    private WeeklyReport weeklyReport = new WeeklyReport();

    @PostConstruct
    void validate() {
        if (jwtSecret == null || jwtSecret.length() < 32) {
            throw new IllegalStateException("JWT_SECRET must be at least 32 characters");
        }
        requireHttpUrl("APP_BASE_URL", appBaseUrl, true);
        requireHttpUrl("FRONTEND_ORIGIN", frontendOrigin, false);
        if (!Set.of("none", "email", "slack").contains(deliveryChannel)) {
            throw new IllegalStateException("DELIVERY_CHANNEL must be none, email or slack");
        }
        if (deliveryChannel.equals("slack") && !slackWebhookUrl.isBlank()) {
            URI uri = URI.create(slackWebhookUrl);
            boolean allowedHost = "hooks.slack.com".equals(uri.getHost()) || "hooks.slack-gov.com".equals(uri.getHost());
            if (!"https".equals(uri.getScheme()) || !allowedHost || !uri.getPath().startsWith("/services/")) {
                throw new IllegalStateException("SLACK_WEBHOOK_URL must be an HTTPS Slack incoming webhook");
            }
        }
        if (devAuthEnabled && !isLocalHost(appBaseUrl, frontendOrigin)) {
            log.warn("DEV_AUTH_ENABLED is on for non-local URLs ({} / {}): /auth/dev/login issues "
                    + "JWTs to any caller, so this instance has no authentication", appBaseUrl, frontendOrigin);
        }
        if (weeklyReport.getDay() < 0 || weeklyReport.getDay() > 6
                || weeklyReport.getHour() < 0 || weeklyReport.getHour() > 23
                || weeklyReport.getMinute() < 0 || weeklyReport.getMinute() > 59) {
            throw new IllegalStateException(
                    "WEEKLY_REPORT_DAY must be 0-6, hour 0-23 and minute 0-59");
        }
    }

    /**
     * Password-less local login. Enabled solely by DEV_AUTH_ENABLED so an
     * operator can run the app without Google OAuth; it authenticates nobody.
     */
    public boolean devAuthAllowed() {
        return devAuthEnabled;
    }

    public boolean googleConfigured() {
        return !googleClientId.isBlank() && !googleClientSecret.isBlank();
    }

    public boolean smtpConfigured() {
        return !smtp.getHost().isBlank() && !smtp.getFrom().isBlank();
    }

    public List<Long> deliveryUserIds() {
        return csv(deliveryUserIds).stream()
                .filter(value -> value.matches("\\d+"))
                .map(Long::valueOf)
                .toList();
    }

    public Set<String> pilotAllowedEmails() {
        Set<String> emails = new LinkedHashSet<>();
        for (String value : csv(pilotAllowedEmails)) {
            String email = value.trim().toLowerCase();
            if (!email.matches("[^@\\s]+@[^@\\s]+\\.[^@\\s]+")) {
                throw new IllegalStateException("PILOT_ALLOWED_EMAILS must contain individual email addresses");
            }
            emails.add(email);
        }
        return emails;
    }

    public String frontendOrigin() {
        return stripTrailingSlash(frontendOrigin);
    }

    public String appBaseUrl() {
        return stripTrailingSlash(appBaseUrl);
    }

    private static List<String> csv(String value) {
        if (value == null || value.isBlank()) {
            return List.of();
        }
        return Arrays.stream(value.split(",")).map(String::trim).filter(v -> !v.isEmpty()).toList();
    }

    private static String stripTrailingSlash(String value) {
        return value.endsWith("/") ? value.substring(0, value.length() - 1) : value;
    }

    private static boolean isLocalHost(String... urls) {
        return Arrays.stream(urls).allMatch(url -> {
            String host = URI.create(url).getHost();
            return "localhost".equals(host) || "127.0.0.1".equals(host) || "::1".equals(host);
        });
    }

    private static void requireHttpUrl(String name, String value, boolean allowPath) {
        URI uri = URI.create(value);
        if (!"http".equals(uri.getScheme()) && !"https".equals(uri.getScheme())) {
            throw new IllegalStateException(name + " must be an HTTP(S) URL");
        }
        if (uri.getHost() == null || uri.getQuery() != null || uri.getFragment() != null) {
            throw new IllegalStateException(name + " must be an HTTP(S) URL without query or fragment");
        }
        if (!allowPath && uri.getPath() != null && !uri.getPath().isEmpty() && !"/".equals(uri.getPath())) {
            throw new IllegalStateException(name + " must be an origin without a path");
        }
    }

    @Data
    public static class Smtp {
        private String host = "";
        private int port = 587;
        private String username = "";
        private String password = "";
        private String from = "";
        private boolean starttls = true;
    }

    @Data
    public static class Scan {
        private long pollIntervalMs = 1500;
        private int workers = 2;
        private int regionThreads = 4;
    }

    @Data
    public static class Automation {
        private long dispatchIntervalMs = 15000;
    }

    @Data
    public static class Delivery {
        private long dispatchIntervalMs = 30000;
    }

    @Data
    public static class Maintenance {
        private long intervalMs = 300000;
    }

    @Data
    public static class Workers {
        private boolean enabled = true;
    }

    /** Monday=0, matching the Python scheduler's weekday convention. */
    @Data
    public static class WeeklyReport {
        private int day = 0;
        private int hour = 9;
        private int minute = 0;
    }
}
