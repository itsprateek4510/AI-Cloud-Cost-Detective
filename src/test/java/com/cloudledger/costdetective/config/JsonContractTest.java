package com.cloudledger.costdetective.config;

import com.cloudledger.costdetective.dto.ScanDtos.FindingResponse;
import com.cloudledger.costdetective.dto.ScanDtos.ScanQueuedResponse;
import com.cloudledger.costdetective.dto.ScanDtos.ScanResponse;
import com.cloudledger.costdetective.dto.ScanDtos.Totals;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import org.junit.jupiter.api.Test;
import org.springframework.http.converter.json.Jackson2ObjectMapperBuilder;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class JsonContractTest {

    private final ObjectMapper mapper = mapper();

    private static ObjectMapper mapper() {
        Jackson2ObjectMapperBuilder builder = Jackson2ObjectMapperBuilder.json()
                .propertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE);
        new JacksonConfig().bigDecimalAsString().customize(builder);
        return builder.build();
    }

    @Test
    void serializesCamelCaseRecordsAsSnakeCase() throws Exception {
        ScanQueuedResponse response = new ScanQueuedResponse(42L);

        assertThat(mapper.writeValueAsString(response)).isEqualTo("{\"scan_id\":42,\"status\":\"pending\"}");
    }

    @Test
    void serializesMoneyAsStrings() throws Exception {
        ScanResponse response = new ScanResponse(
                1L, 2L, "completed", 100,
                new Totals(3, new BigDecimal("12.30")),
                List.of(new FindingResponse(9L, "ebs_unattached", "vol-0123456789abcdef0", "ebs",
                        "us-east-1", "high", "Unattached EBS volume", "No attachments.",
                        new BigDecimal("8.00"), Map.of("size_gib", 100))),
                List.of(),
                null,
                OffsetDateTime.of(2026, 12, 9, 10, 0, 0, 0, ZoneOffset.UTC),
                null);

        String json = mapper.writeValueAsString(response);

        assertThat(json).contains("\"scan_id\":1")
                .contains("\"account_id\":2")
                .contains("\"findings_count\":3")
                .contains("\"savings_monthly\":\"12.30\"")
                .contains("\"savings_monthly\":\"8.00\"")
                .contains("\"completed_at\":null");
        assertThat(json).doesNotContain("\"scanId\"", "\"savingsMonthly\"");
    }

    @Test
    void readsSnakeCaseRequests() throws Exception {
        var request = mapper.readValue("{\"account_id\":7}", com.cloudledger.costdetective.dto.ScanDtos.CreateScanRequest.class);

        assertThat(request.accountId()).isEqualTo(7L);
    }
}
