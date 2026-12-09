package com.cloudledger.costdetective.service;

import com.cloudledger.costdetective.aws.AwsSessionService;
import com.cloudledger.costdetective.dto.AccountDtos.*;
import com.cloudledger.costdetective.exception.ApiException;
import com.cloudledger.costdetective.model.AwsAccount;
import com.cloudledger.costdetective.repository.AwsAccountRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import software.amazon.awssdk.awscore.exception.AwsServiceException;
import software.amazon.awssdk.core.exception.SdkClientException;
import software.amazon.awssdk.core.exception.SdkException;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Slf4j
@Service
public class AccountService {

    private static final String GUIDANCE = "Deploy the customer-role template in your AWS account. "
            + "Set TrustedPrincipalArn to the app's AWS account or execution-role ARN and ExternalId to the "
            + "external_id below. Then submit account_id, the resulting role_arn, and external_id to POST /accounts/verify.";

    private final AwsAccountRepository accounts;
    private final AwsSessionService aws;
    private final TransactionTemplate transactionTemplate;
    private final SecureRandom random = new SecureRandom();

    public AccountService(AwsAccountRepository accounts, AwsSessionService aws,
                          PlatformTransactionManager transactionManager) {
        this.accounts = accounts;
        this.aws = aws;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    @Transactional(readOnly = true)
    public List<AccountResponse> list(Long userId) {
        return accounts.findByUserIdOrderByIdAsc(userId).stream()
                .map(account -> new AccountResponse(account.getId(), account.getRoleArn(),
                        account.getExternalId(), account.getVerifiedAt()))
                .toList();
    }

    @Transactional
    public AccountCreatedResponse create(Long userId, String roleArn) {
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        AwsAccount account = new AwsAccount();
        account.setUserId(userId);
        account.setRoleArn(roleArn);
        account.setExternalId(Base64.getUrlEncoder().withoutPadding().encodeToString(bytes));
        accounts.save(account);
        return new AccountCreatedResponse(account.getId(), account.getRoleArn(), account.getExternalId(),
                "infra/customer-role.yaml", GUIDANCE);
    }

    public AccountVerifiedResponse verify(Long userId, VerifyAccountRequest request) {
        AwsAccount account = accounts.findByIdAndUserId(request.accountId(), userId)
                .orElseThrow(() -> ApiException.notFound("Account not found"));
        if (!constantTimeEquals(account.getExternalId(), request.externalId())) {
            throw ApiException.badRequest("ExternalId does not match this account");
        }

        List<String> regions;
        try {
            var credentials = aws.assumeRole(request.roleArn(), account.getExternalId());
            regions = aws.enabledRegions(credentials);
        } catch (AwsServiceException ex) {
            // A service-side rejection (trust policy, ExternalId, IAM permission)
            // is actionable by the customer and must match the Python 400 response.
            log.info("AWS verification rejected for account {}: {}", account.getId(), ex.getClass().getSimpleName());
            clearVerification(account.getId());
            throw ApiException.badRequest(
                    "AWS verification failed. Check the role trust, ExternalId and DescribeRegions permission.");
        } catch (SdkClientException ex) {
            // Credentials, DNS or network failures are operator problems, not a
            // bad role ARN, so they must not be reported as a client error.
            log.warn("AWS verification unavailable for account {}", account.getId(), ex);
            clearVerification(account.getId());
            throw ApiException.unavailable("AWS is unavailable or the app's AWS credentials are missing");
        } catch (SdkException ex) {
            log.warn("AWS verification failed for account {}", account.getId(), ex);
            clearVerification(account.getId());
            throw ApiException.unavailable("AWS is unavailable or the app's AWS credentials are missing");
        }

        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        OffsetDateTime expiresAt = now.plus(15, ChronoUnit.MINUTES);
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("regions", regions);
        metadata.put("checked_at", now.toString());
        metadata.put("expires_at", expiresAt.toString());

        transactionTemplate.executeWithoutResult(status -> accounts.findById(account.getId()).ifPresent(current -> {
            current.setRoleArn(request.roleArn());
            current.setVerifiedAt(now);
            current.setVerificationMetadata(metadata);
        }));
        return new AccountVerifiedResponse(account.getId(), true, regions, expiresAt);
    }

    public void clearVerification(Long accountId) {
        transactionTemplate.executeWithoutResult(status -> accounts.findById(accountId).ifPresent(account -> {
            account.setVerifiedAt(null);
            account.setVerificationMetadata(null);
        }));
    }

    private static boolean constantTimeEquals(String left, String right) {
        if (left == null || right == null) {
            return false;
        }
        return MessageDigest.isEqual(left.getBytes(StandardCharsets.UTF_8), right.getBytes(StandardCharsets.UTF_8));
    }
}
