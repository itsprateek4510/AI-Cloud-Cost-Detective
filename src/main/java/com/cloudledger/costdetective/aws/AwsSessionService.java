package com.cloudledger.costdetective.aws;

import com.cloudledger.costdetective.config.AppProperties;
import org.springframework.stereotype.Service;
import software.amazon.awssdk.auth.credentials.AwsCredentials;
import software.amazon.awssdk.auth.credentials.AwsSessionCredentials;
import software.amazon.awssdk.auth.credentials.DefaultCredentialsProvider;
import software.amazon.awssdk.core.client.config.ClientOverrideConfiguration;
import software.amazon.awssdk.core.retry.RetryMode;
import software.amazon.awssdk.core.retry.RetryPolicy;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.ec2.Ec2Client;
import software.amazon.awssdk.services.ec2.model.DescribeRegionsResponse;
import software.amazon.awssdk.services.sts.StsClient;
import software.amazon.awssdk.services.sts.model.Credentials;

import java.time.Duration;
import java.util.List;
import java.util.Objects;

@Service
public class AwsSessionService {

    private final AppProperties properties;
    private final ClientOverrideConfiguration overrideConfiguration;

    public AwsSessionService(AppProperties properties) {
        this.properties = properties;
        this.overrideConfiguration = ClientOverrideConfiguration.builder()
                .retryPolicy(RetryPolicy.builder(RetryMode.ADAPTIVE).numRetries(3).build())
                .apiCallTimeout(Duration.ofSeconds(30))
                .apiCallAttemptTimeout(Duration.ofSeconds(10))
                .build();
    }

    /** Assumes the customer role using the app's own environment/instance credentials. */
    public AwsCredentials assumeRole(String roleArn, String externalId) {
        try (StsClient sts = StsClient.builder()
                .region(Region.of(properties.getAwsRegion()))
                .overrideConfiguration(overrideConfiguration)
                .credentialsProvider(DefaultCredentialsProvider.create())
                .build()) {
            Credentials credentials = sts.assumeRole(request -> request
                    .roleArn(roleArn)
                    .roleSessionName("cost-detective-verify")
                    .externalId(externalId)
                    .durationSeconds(900)).credentials();
            return AwsSessionCredentials.create(
                    credentials.accessKeyId(), credentials.secretAccessKey(), credentials.sessionToken());
        }
    }

    public List<String> enabledRegions(AwsCredentials credentials) {
        try (Ec2Client ec2 = Ec2Client.builder()
                .region(Region.of(properties.getAwsRegion()))
                .overrideConfiguration(overrideConfiguration)
                .credentialsProvider(software.amazon.awssdk.auth.credentials.StaticCredentialsProvider.create(credentials))
                .build()) {
            DescribeRegionsResponse response = ec2.describeRegions(request -> request.allRegions(false));
            return response.regions().stream()
                    .filter(region -> !Objects.equals(region.optInStatus(), "not-opted-in"))
                    .map(region -> region.regionName())
                    .distinct()
                    .sorted()
                    .toList();
        }
    }

    public ClientOverrideConfiguration overrideConfiguration() {
        return overrideConfiguration;
    }

    public Region defaultRegion() {
        return Region.of(properties.getAwsRegion());
    }
}
