package com.cloudledger.costdetective.aws;

import software.amazon.awssdk.auth.credentials.AwsCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.core.client.config.ClientOverrideConfiguration;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.cloudwatch.CloudWatchClient;
import software.amazon.awssdk.services.cloudwatchlogs.CloudWatchLogsClient;
import software.amazon.awssdk.services.ec2.Ec2Client;
import software.amazon.awssdk.services.elasticloadbalancing.ElasticLoadBalancingClient;
import software.amazon.awssdk.services.elasticloadbalancingv2.ElasticLoadBalancingV2Client;
import software.amazon.awssdk.services.rds.RdsClient;

import java.util.ArrayList;
import java.util.List;

/**
 * Lazily created, region-scoped AWS clients for one assumed-role session.
 * Clients are reused within a region scan and never shared across threads.
 */
public class AwsRegionContext implements AutoCloseable {

    private final AwsCredentials credentials;
    private final Region region;
    private final ClientOverrideConfiguration override;
    private final List<AutoCloseable> open = new ArrayList<>();

    private Ec2Client ec2;
    private CloudWatchClient cloudWatch;
    private CloudWatchLogsClient logs;
    private RdsClient rds;
    private ElasticLoadBalancingV2Client elbv2;
    private ElasticLoadBalancingClient elb;

    public AwsRegionContext(AwsCredentials credentials, String region, ClientOverrideConfiguration override) {
        this.credentials = credentials;
        this.region = Region.of(region);
        this.override = override;
    }

    public String region() {
        return region.id();
    }

    public Ec2Client ec2() {
        if (ec2 == null) {
            ec2 = Ec2Client.builder().region(region).overrideConfiguration(override)
                    .credentialsProvider(StaticCredentialsProvider.create(credentials)).build();
            open.add(ec2);
        }
        return ec2;
    }

    public CloudWatchClient cloudWatch() {
        if (cloudWatch == null) {
            cloudWatch = CloudWatchClient.builder().region(region).overrideConfiguration(override)
                    .credentialsProvider(StaticCredentialsProvider.create(credentials)).build();
            open.add(cloudWatch);
        }
        return cloudWatch;
    }

    public CloudWatchLogsClient logs() {
        if (logs == null) {
            logs = CloudWatchLogsClient.builder().region(region).overrideConfiguration(override)
                    .credentialsProvider(StaticCredentialsProvider.create(credentials)).build();
            open.add(logs);
        }
        return logs;
    }

    public RdsClient rds() {
        if (rds == null) {
            rds = RdsClient.builder().region(region).overrideConfiguration(override)
                    .credentialsProvider(StaticCredentialsProvider.create(credentials)).build();
            open.add(rds);
        }
        return rds;
    }

    public ElasticLoadBalancingV2Client elbv2() {
        if (elbv2 == null) {
            elbv2 = ElasticLoadBalancingV2Client.builder().region(region).overrideConfiguration(override)
                    .credentialsProvider(StaticCredentialsProvider.create(credentials)).build();
            open.add(elbv2);
        }
        return elbv2;
    }

    public ElasticLoadBalancingClient elb() {
        if (elb == null) {
            elb = ElasticLoadBalancingClient.builder().region(region).overrideConfiguration(override)
                    .credentialsProvider(StaticCredentialsProvider.create(credentials)).build();
            open.add(elb);
        }
        return elb;
    }

    @Override
    public void close() {
        open.forEach(client -> {
            try {
                client.close();
            } catch (Exception ignored) {
                // Closing a client must never fail a scan.
            }
        });
        open.clear();
    }
}
