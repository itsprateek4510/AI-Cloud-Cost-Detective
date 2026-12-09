package com.cloudledger.costdetective.llm;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class NarrativeValidatorTest {

    @Test
    void acceptsPlainProse() {
        assertThat(NarrativeValidator.requireNarrative("Review idle compute before resizing."))
                .isEqualTo("Review idle compute before resizing.");
    }

    @Test
    void permitsServiceNamesButRejectsOtherNumbers() {
        assertThat(NarrativeValidator.requireNarrative("Review idle EC2 and S3 usage."))
                .isEqualTo("Review idle EC2 and S3 usage.");
        assertThatThrownBy(() -> NarrativeValidator.requireNarrative("Review idle EC2 and S3 usage in 3 regions."))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejectsDigits() {
        assertThatThrownBy(() -> NarrativeValidator.requireNarrative("Save 20 dollars."))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejectsNumberWords() {
        assertThatThrownBy(() -> NarrativeValidator.requireNarrative("Two volumes are unattached."))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> NarrativeValidator.requireNarrative("Spend is up twenty percent."))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejectsCurrencySymbols() {
        assertThatThrownBy(() -> NarrativeValidator.requireNarrative("The bill is €."))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> NarrativeValidator.requireNarrative("The bill is $."))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejectsResourceIdentifiers() {
        assertThatThrownBy(() -> NarrativeValidator.requireNarrative(
                "Check arn:aws:ec2:us-east-1:123456789012:instance/i-12345678."))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> NarrativeValidator.requireNarrative("Delete vol-0123456789abcdef0."))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejectsEmptyAndOverlongProse() {
        assertThatThrownBy(() -> NarrativeValidator.requireNarrative("   "))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> NarrativeValidator.requireNarrative("a".repeat(2001)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> NarrativeValidator.requireNarrative(null))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
