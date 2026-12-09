package com.cloudledger.costdetective.aws;

import com.cloudledger.costdetective.config.AppProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.DefaultResourceLoader;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PricingServiceTest {

    private final PricingService pricing = new PricingService(
            new AppProperties(), new DefaultResourceLoader(), new ObjectMapper());

    @Test
    void pricesHourlyResourcesForAFullMonth() {
        PricingService.PriceEstimate estimate = pricing.estimate("us-east-1", "ec2", "t3.micro", BigDecimal.ONE);

        // 0.0104/hour * 730 hours
        assertThat(estimate.known()).isTrue();
        assertThat(estimate.amount()).isEqualByComparingTo("7.59");
    }

    @Test
    void pricesStorageWithoutMultiplyingByHours() {
        PricingService.PriceEstimate estimate = pricing.estimate("us-east-1", "ebs", "gp3", new BigDecimal("100"));

        // 0.08/GiB-month * 100 GiB
        assertThat(estimate.amount()).isEqualByComparingTo("8.00");
    }

    @Test
    void defaultsQuantityToOne() {
        assertThat(pricing.estimate("us-east-1", "ebs", "gp3", null).amount())
                .isEqualByComparingTo("0.08");
    }

    @Test
    void unknownRegionClaimsNoSavings() {
        PricingService.PriceEstimate estimate = pricing.estimate("eu-central-1", "ec2", "t3.micro", BigDecimal.ONE);

        assertThat(estimate.known()).isFalse();
        assertThat(estimate.amount()).isEqualByComparingTo("0.00");
        assertThat(estimate.note()).contains("Unknown price");
    }

    @Test
    void unknownVariantClaimsNoSavings() {
        PricingService.PriceEstimate estimate = pricing.estimate("us-east-1", "ec2", "m7g.large", BigDecimal.ONE);

        assertThat(estimate.known()).isFalse();
        assertThat(estimate.amount()).isEqualByComparingTo("0.00");
    }

    @Test
    void negativeQuantityIsRejected() {
        assertThatThrownBy(() -> pricing.estimate("us-east-1", "ebs", "gp3", new BigDecimal("-1")))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void roundsHalfUpToCents() {
        // 0.0104 * 3 * 730 = 22.776 -> 22.78
        assertThat(pricing.estimate("us-east-1", "ec2", "t3.micro", new BigDecimal("3")).amount())
                .isEqualByComparingTo("22.78");
    }
}
