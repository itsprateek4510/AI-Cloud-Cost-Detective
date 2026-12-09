package com.cloudledger.costdetective.service;

import com.cloudledger.costdetective.config.AppProperties;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ReportSenderTest {

    private final ObjectMapper mapper = new ObjectMapper();
    private HttpServer server;

    @AfterEach
    void stopServer() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    void sendsEscapedSlackPayloadWithMentionsAndPreviewsDisabled() throws Exception {
        AtomicReference<String> body = new AtomicReference<>();
        String url = startServer(200, body);

        AppProperties properties = new AppProperties();
        properties.setSlackWebhookUrl(url);
        ReportSender sender = new ReportSender(properties, mapper);

        sender.sendSlack("Finding <b>EC2</b> & owner");

        JsonNode payload = mapper.readTree(body.get());
        assertThat(payload.path("text").asText())
                .isEqualTo("Finding &lt;b&gt;EC2&lt;/b&gt; &amp; owner");
        assertThat(payload.path("mrkdwn").asBoolean()).isFalse();
        assertThat(payload.path("link_names").asBoolean()).isFalse();
        assertThat(payload.path("unfurl_links").asBoolean()).isFalse();
        assertThat(payload.path("unfurl_media").asBoolean()).isFalse();
    }

    @Test
    void rejectsNonSuccessSlackResponses() throws Exception {
        String url = startServer(500, new AtomicReference<>());
        AppProperties properties = new AppProperties();
        properties.setSlackWebhookUrl(url);
        ReportSender sender = new ReportSender(properties, mapper);

        assertThatThrownBy(() -> sender.sendSlack("report"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("rejected");
    }

    @Test
    void reportsWhichChannelsAreConfigured() {
        AppProperties properties = new AppProperties();
        ReportSender sender = new ReportSender(properties, mapper);
        assertThat(sender.configured("email")).isFalse();
        assertThat(sender.configured("slack")).isFalse();
        assertThat(sender.configured("unknown")).isFalse();

        properties.setSlackWebhookUrl("https://hooks.slack.com/services/test");
        assertThat(sender.configured("slack")).isTrue();

        properties.getSmtp().setHost("smtp.example.test");
        properties.getSmtp().setFrom("reports@example.test");
        assertThat(sender.configured("email")).isTrue();
    }

    @Test
    void refusesEmailCredentialsWithoutStartTlsBeforeConnecting() {
        AppProperties properties = new AppProperties();
        properties.getSmtp().setHost("smtp.example.test");
        properties.getSmtp().setFrom("reports@example.test");
        properties.getSmtp().setUsername("user");
        properties.getSmtp().setPassword("secret");
        properties.getSmtp().setStarttls(false);
        ReportSender sender = new ReportSender(properties, mapper);

        assertThatThrownBy(() -> sender.sendEmail("owner@example.test", "subject", "text"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("STARTTLS");
    }

    private String startServer(int status, AtomicReference<String> body) throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/services/test", exchange -> {
            body.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            exchange.sendResponseHeaders(status, -1);
            exchange.close();
        });
        server.start();
        return "http://127.0.0.1:" + server.getAddress().getPort() + "/services/test";
    }
}
