package com.cloudledger.costdetective.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.time.OffsetDateTime;
import java.util.List;

public final class AccountDtos {

    private AccountDtos() {
    }

    public static final String ROLE_ARN_PATTERN =
            "^arn:aws(?:-us-gov|-cn)?:iam::[0-9]{12}:role/[A-Za-z0-9_+=,.@/\\-]+$";

    public record CreateAccountRequest(
            @Pattern(regexp = ROLE_ARN_PATTERN, message = "must be a valid IAM role ARN")
            @Size(max = 2048)
            String roleArn) {
    }

    public record VerifyAccountRequest(
            @NotNull @Positive Long accountId,
            @NotBlank @Pattern(regexp = ROLE_ARN_PATTERN, message = "must be a valid IAM role ARN")
            @Size(max = 2048) String roleArn,
            @NotBlank @Size(min = 1, max = 128)
            @Pattern(regexp = "^[A-Za-z0-9_-]+$", message = "must contain only letters, digits, underscore or dash")
            String externalId) {
    }

    public record AccountResponse(
            Long id,
            String roleArn,
            String externalId,
            OffsetDateTime verifiedAt) {
    }

    public record AccountCreatedResponse(
            Long id,
            String roleArn,
            String externalId,
            String templatePath,
            String guidance) {
    }

    public record AccountVerifiedResponse(
            Long accountId,
            boolean verified,
            List<String> regions,
            OffsetDateTime expiresAt) {
    }
}
