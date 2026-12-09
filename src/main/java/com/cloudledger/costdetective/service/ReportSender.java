package com.cloudledger.costdetective.service;

import com.cloudledger.costdetective.config.AppProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Properties;

/**
 * Delivers one already-composed report over the configured channel. Transport
 * failures are surfaced to the caller so delivery state is recorded; nothing is
 * retried automatically because a retry could duplicate a message.
 */
@Slf4j
@Component
public class ReportSender {

    private final AppProperties properties;
    private final ObjectMapper objectMapper;
    private final HttpClient http;

    public ReportSender(AppProperties properties, ObjectMapper objectMapper) {
        this.properties = properties;
        this.objectMapper = objectMapper;
        this.http = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(5))
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
    }

    public boolean configured(String channel) {
        if ("slack".equals(channel)) {
            return !properties.getSlackWebhookUrl().isBlank();
        }
        if ("email".equals(channel)) {
            return properties.smtpConfigured();
        }
        return false;
    }

    public void send(String channel, String recipient, String subject, String text) {
        switch (channel) {
            case "slack" -> sendSlack(text);
            case "email" -> sendEmail(recipient, subject, text);
            default -> throw new IllegalArgumentException("Unknown delivery channel");
        }
    }

    public void sendEmail(String recipient, String subject, String text) {
        AppProperties.Smtp smtp = properties.getSmtp();
        if (!properties.smtpConfigured()) {
            throw new IllegalStateException("SMTP is not configured");
        }
        if (!smtp.getUsername().isBlank() && !smtp.isStarttls()) {
            throw new IllegalStateException("SMTP credentials require STARTTLS");
        }
        JavaMailSenderImpl sender = new JavaMailSenderImpl();
        sender.setHost(smtp.getHost());
        sender.setPort(smtp.getPort());
        sender.setDefaultEncoding("UTF-8");
        if (!smtp.getUsername().isBlank()) {
            sender.setUsername(smtp.getUsername());
            sender.setPassword(smtp.getPassword());
        }
        Properties mail = sender.getJavaMailProperties();
        mail.put("mail.transport.protocol", "smtp");
        mail.put("mail.smtp.auth", String.valueOf(!smtp.getUsername().isBlank()));
        mail.put("mail.smtp.starttls.enable", String.valueOf(smtp.isStarttls()));
        mail.put("mail.smtp.connectiontimeout", "10000");
        mail.put("mail.smtp.timeout", "10000");
        mail.put("mail.smtp.writetimeout", "10000");

        sender.send(mime -> {
            MimeMessageHelper helper = new MimeMessageHelper(mime, false, "UTF-8");
            helper.setFrom(smtp.getFrom());
            helper.setTo(recipient);
            helper.setSubject(subject);
            helper.setText(text, false);
        });
    }

    /**
     * Slack incoming webhooks are secrets in their URL, so neither the URL nor
     * the response body is logged. Mentions, markup and previews are disabled
     * and the text is escaped for Slack's HTML entity handling.
     */
    public void sendSlack(String text) {
        String webhook = properties.getSlackWebhookUrl();
        if (webhook.isBlank()) {
            throw new IllegalStateException("Slack webhook is not configured");
        }
        try {
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("text", escapeSlack(text));
            payload.put("mrkdwn", false);
            payload.put("link_names", false);
            payload.put("unfurl_links", false);
            payload.put("unfurl_media", false);

            HttpRequest request = HttpRequest.newBuilder(URI.create(webhook))
                    .timeout(Duration.ofSeconds(10))
                    .header("Content-Type", "application/json")
                    .header("Accept", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(
                            objectMapper.writeValueAsString(payload), StandardCharsets.UTF_8))
                    .build();
            HttpResponse<Void> response = http.send(request, HttpResponse.BodyHandlers.discarding());
            if (response.statusCode() / 100 != 2) {
                throw new IllegalStateException("Slack webhook rejected the report");
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Slack delivery was interrupted", ex);
        } catch (java.io.IOException ex) {
            throw new IllegalStateException("Slack delivery failed", ex);
        }
    }

    static String escapeSlack(String text) {
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }
}
