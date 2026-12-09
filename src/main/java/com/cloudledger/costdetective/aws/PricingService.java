package com.cloudledger.costdetective.aws;

import com.cloudledger.costdetective.config.AppProperties;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.core.io.ResourceLoader;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Set;

/**
 * Deterministic, offline pricing table. Rates are illustrative monthly USD
 * estimates, never billing quotes, and unknown prices claim zero savings.
 */
@Service
public class PricingService {

    private static final Set<String> HOURLY_KINDS = Set.of("ec2", "eip", "nat", "load_balancer");

    private final JsonNode table;
    private final String note;

    public PricingService(AppProperties properties, ResourceLoader resourceLoader, ObjectMapper objectMapper) {
        this.table = load(properties.getPriceTable(), resourceLoader, objectMapper);
        if (!"USD".equals(table.path("currency").asText())) {
            throw new IllegalStateException("Price table must use USD");
        }
        this.note = table.path("note").asText("Configured rough monthly USD estimate; not a billing quote.");
    }

    public PriceEstimate estimate(String region, String kind, String variant, BigDecimal quantity) {
        BigDecimal safeQuantity = quantity == null ? BigDecimal.ONE : quantity;
        if (safeQuantity.signum() < 0) {
            throw new IllegalArgumentException("Pricing quantity must be nonnegative");
        }
        JsonNode rateNode = table.path("regions").path(region).path(kind);
        if (rateNode.isObject()) {
            rateNode = variant == null ? rateNode.path("null") : rateNode.path(variant);
        }
        if (rateNode.isMissingNode() || rateNode.isNull()) {
            return new PriceEstimate(BigDecimal.ZERO.setScale(2), false,
                    "Unknown price for " + region + "/" + kind + "/" + (variant == null ? "base" : variant) + "; no savings claimed.");
        }
        BigDecimal rate = new BigDecimal(rateNode.asText());
        if (rate.signum() < 0) {
            throw new IllegalStateException("Configured rates must be nonnegative");
        }
        BigDecimal hours = HOURLY_KINDS.contains(kind)
                ? new BigDecimal(table.path("monthly_hours").asText("730"))
                : BigDecimal.ONE;
        if (hours.signum() <= 0) {
            throw new IllegalStateException("Monthly hours must be positive");
        }
        BigDecimal amount = rate.multiply(safeQuantity).multiply(hours).setScale(2, RoundingMode.HALF_UP);
        return new PriceEstimate(amount, true, note);
    }

    public PriceEstimate estimate(String region, String kind) {
        return estimate(region, kind, null, BigDecimal.ONE);
    }

    private static JsonNode load(String location, ResourceLoader loader, ObjectMapper objectMapper) {
        Resource resource = location.startsWith("classpath:")
                ? new ClassPathResource(location.substring("classpath:".length()))
                : loader.getResource(location);
        try (InputStream in = resource.getInputStream()) {
            return objectMapper.readTree(in);
        } catch (IOException ex) {
            throw new IllegalStateException("Unable to read price table: " + location, ex);
        }
    }

    public record PriceEstimate(BigDecimal amount, boolean known, String note) {
    }
}
