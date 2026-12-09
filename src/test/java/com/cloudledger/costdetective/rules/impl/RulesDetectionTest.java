package com.cloudledger.costdetective.rules.impl;

import com.cloudledger.costdetective.aws.AwsRegionContext;
import com.cloudledger.costdetective.aws.MetricsSupport;
import com.cloudledger.costdetective.aws.PricingService;
import com.cloudledger.costdetective.config.AppProperties;
import com.cloudledger.costdetective.rules.FindingCandidate;
import com.cloudledger.costdetective.rules.RuleResult;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.DefaultResourceLoader;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.services.cloudwatch.CloudWatchClient;
import software.amazon.awssdk.services.cloudwatch.model.Datapoint;
import software.amazon.awssdk.services.cloudwatch.model.GetMetricStatisticsRequest;
import software.amazon.awssdk.services.cloudwatch.model.GetMetricStatisticsResponse;
import software.amazon.awssdk.services.cloudwatchlogs.CloudWatchLogsClient;
import software.amazon.awssdk.services.cloudwatchlogs.model.DescribeLogGroupsRequest;
import software.amazon.awssdk.services.cloudwatchlogs.model.DescribeLogGroupsResponse;
import software.amazon.awssdk.services.cloudwatchlogs.model.LogGroup;
import software.amazon.awssdk.services.cloudwatchlogs.paginators.DescribeLogGroupsIterable;
import software.amazon.awssdk.services.ec2.Ec2Client;
import software.amazon.awssdk.services.ec2.model.*;
import software.amazon.awssdk.services.ec2.paginators.DescribeInstancesIterable;
import software.amazon.awssdk.services.ec2.paginators.DescribeNatGatewaysIterable;
import software.amazon.awssdk.services.ec2.paginators.DescribeSnapshotsIterable;
import software.amazon.awssdk.services.ec2.paginators.DescribeVolumesIterable;
import software.amazon.awssdk.services.elasticloadbalancing.ElasticLoadBalancingClient;
import software.amazon.awssdk.services.elasticloadbalancing.model.DescribeLoadBalancersRequest;
import software.amazon.awssdk.services.elasticloadbalancing.model.DescribeLoadBalancersResponse;
import software.amazon.awssdk.services.elasticloadbalancingv2.ElasticLoadBalancingV2Client;
import software.amazon.awssdk.services.elasticloadbalancingv2.model.LoadBalancer;
import software.amazon.awssdk.services.elasticloadbalancingv2.model.LoadBalancerState;
import software.amazon.awssdk.services.elasticloadbalancingv2.model.LoadBalancerStateEnum;
import software.amazon.awssdk.services.elasticloadbalancingv2.model.LoadBalancerTypeEnum;
import software.amazon.awssdk.services.rds.RdsClient;
import software.amazon.awssdk.services.rds.model.DBInstance;
import software.amazon.awssdk.services.rds.model.DescribeDbInstancesRequest;
import software.amazon.awssdk.services.rds.model.DescribeDbInstancesResponse;
import software.amazon.awssdk.services.rds.model.Tag;
import software.amazon.awssdk.services.rds.paginators.DescribeDBInstancesIterable;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class RulesDetectionTest {

    private final PricingService pricing = pricing();

    @Test
    void flagsOnlyAvailableUnattachedEbsVolumes() {
        Ec2Client ec2 = mock(Ec2Client.class);
        Volume idle = Volume.builder().volumeId("vol-idle").state(VolumeState.AVAILABLE)
                .volumeType(VolumeType.GP3).size(100).attachments(List.of()).build();
        Volume attached = Volume.builder().volumeId("vol-used").state(VolumeState.IN_USE)
                .volumeType(VolumeType.GP3).size(10)
                .attachments(VolumeAttachment.builder().instanceId("i-1").build()).build();
        mockVolumes(ec2, idle, attached);

        RuleResult result = new EbsUnattachedRule(pricing).scan(ec2Context(ec2), "us-east-1");

        assertThat(result.skippedChecks()).isEmpty();
        assertThat(result.findings()).hasSize(1);
        FindingCandidate finding = result.findings().get(0);
        assertThat(finding.resourceId()).isEqualTo("vol-idle");
        assertThat(finding.savingsMonthly()).isEqualByComparingTo("8.00");
    }

    @Test
    void flagsOnlyUnassociatedElasticIpsAndClaimsNoSavingsForCustomerPools() {
        Ec2Client ec2 = mock(Ec2Client.class);
        Address idle = Address.builder().allocationId("eipalloc-idle").publicIp("203.0.113.10")
                .publicIpv4Pool("amazon").build();
        Address attached = Address.builder().allocationId("eipalloc-used")
                .instanceId("i-1").publicIpv4Pool("amazon").build();
        Address byoip = Address.builder().allocationId("eipalloc-byoip")
                .publicIpv4Pool("pool-1").customerOwnedIp("198.51.100.10").build();
        when(ec2.describeAddresses()).thenReturn(DescribeAddressesResponse.builder()
                .addresses(idle, attached, byoip).build());

        RuleResult result = new EipUnusedRule(pricing).scan(ec2Context(ec2), "us-east-1");

        assertThat(result.findings()).extracting(FindingCandidate::resourceId)
                .containsExactlyInAnyOrder("eipalloc-idle", "eipalloc-byoip");
        assertThat(result.findings().stream()
                .filter(f -> f.resourceId().equals("eipalloc-idle")).findFirst().orElseThrow()
                .savingsMonthly()).isEqualByComparingTo("3.65");
        assertThat(result.findings().stream()
                .filter(f -> f.resourceId().equals("eipalloc-byoip")).findFirst().orElseThrow()
                .savingsMonthly()).isEqualByComparingTo("0.00");
    }

    @Test
    void flagsLogGroupsWithoutRetentionWithZeroClaimedSavings() {
        CloudWatchLogsClient logs = mock(CloudWatchLogsClient.class);
        LogGroup noRetention = LogGroup.builder().logGroupName("/app/free")
                .storedBytes(1024L * 1024L * 1024L).build();
        LogGroup retained = LogGroup.builder().logGroupName("/app/kept")
                .retentionInDays(30).storedBytes(1024L).build();
        when(logs.describeLogGroups(any(DescribeLogGroupsRequest.class)))
                .thenReturn(DescribeLogGroupsResponse.builder()
                        .logGroups(noRetention, retained).build());
        when(logs.describeLogGroupsPaginator()).thenReturn(
                new DescribeLogGroupsIterable(logs, DescribeLogGroupsRequest.builder().build()));

        RuleResult result = new LogsNoRetentionRule(pricing).scan(logsContext(logs), "us-east-1");

        assertThat(result.findings()).hasSize(1);
        assertThat(result.findings().get(0).resourceId()).isEqualTo("/app/free");
        assertThat(result.findings().get(0).savingsMonthly()).isEqualByComparingTo("0.00");
    }

    @Test
    void flagsOnlyOwnedCompletedSnapshotsAtLeastNinetyDaysOld() {
        Ec2Client ec2 = mock(Ec2Client.class);
        Snapshot old = Snapshot.builder().snapshotId("snap-old").state(SnapshotState.COMPLETED)
                .startTime(Instant.now().minus(100, ChronoUnit.DAYS)).build();
        Snapshot recent = Snapshot.builder().snapshotId("snap-new").state(SnapshotState.COMPLETED)
                .startTime(Instant.now().minus(5, ChronoUnit.DAYS)).build();
        Snapshot pending = Snapshot.builder().snapshotId("snap-pending").state(SnapshotState.PENDING)
                .startTime(Instant.now().minus(200, ChronoUnit.DAYS)).build();
        when(ec2.describeSnapshots(any(DescribeSnapshotsRequest.class)))
                .thenReturn(DescribeSnapshotsResponse.builder()
                        .snapshots(old, recent, pending).build());
        when(ec2.describeSnapshotsPaginator(any(java.util.function.Consumer.class)))
                .thenReturn(new DescribeSnapshotsIterable(ec2,
                        DescribeSnapshotsRequest.builder().ownerIds("self").build()));

        RuleResult result = new OldSnapshotRule().scan(ec2Context(ec2), "us-east-1");

        assertThat(result.findings()).hasSize(1);
        assertThat(result.findings().get(0).resourceId()).isEqualTo("snap-old");
        assertThat(result.findings().get(0).savingsMonthly()).isEqualByComparingTo("0.00");
    }

    @Test
    void flagsDevelopmentRdsButNotProductionTags() {
        RdsClient rds = mock(RdsClient.class);
        DBInstance dev = DBInstance.builder().dbInstanceIdentifier("db-dev")
                .dbInstanceStatus("available").dbInstanceArn("arn:aws:rds:us-east-1:123456789012:db:db-dev")
                .tagList(Tag.builder().key("Environment").value("dev").build()).build();
        DBInstance prod = DBInstance.builder().dbInstanceIdentifier("db-prod")
                .dbInstanceStatus("available").dbInstanceArn("arn:aws:rds:us-east-1:123456789012:db:db-prod")
                .tagList(Tag.builder().key("env").value("production").build()).build();
        DBInstance conflicting = DBInstance.builder().dbInstanceIdentifier("db-mixed")
                .dbInstanceStatus("available").dbInstanceArn("arn:aws:rds:us-east-1:123456789012:db:db-mixed")
                .tagList(Tag.builder().key("Environment").value("dev").build(),
                        Tag.builder().key("env").value("production").build()).build();
        when(rds.describeDBInstances(any(DescribeDbInstancesRequest.class)))
                .thenReturn(DescribeDbInstancesResponse.builder()
                        .dbInstances(dev, prod, conflicting).build());
        when(rds.describeDBInstancesPaginator()).thenReturn(
                new DescribeDBInstancesIterable(rds, DescribeDbInstancesRequest.builder().build()));

        RuleResult result = new DevRdsRule().scan(rdsContext(rds), "us-east-1");

        assertThat(result.findings()).hasSize(1);
        assertThat(result.findings().get(0).resourceId()).isEqualTo("db-dev");
        assertThat(result.findings().get(0).savingsMonthly()).isEqualByComparingTo("0.00");
    }

    @Test
    void flagsIdleEc2OnlyWithCompleteFourteenDayMetrics() {
        Ec2Client ec2 = mock(Ec2Client.class);
        CloudWatchClient cloudWatch = mock(CloudWatchClient.class);
        Instant[] window = MetricsSupport.observationWindow();
        Instance idle = Instance.builder().instanceId("i-idle").instanceType(InstanceType.T3_MICRO)
                .state(InstanceState.builder().name(InstanceStateName.RUNNING).build())
                .launchTime(window[0].minus(1, ChronoUnit.DAYS))
                .platformDetails("Linux/UNIX")
                .placement(Placement.builder().tenancy(Tenancy.DEFAULT).build())
                .build();
        Instance busy = Instance.builder().instanceId("i-busy").instanceType(InstanceType.T3_MICRO)
                .state(InstanceState.builder().name(InstanceStateName.RUNNING).build())
                .launchTime(window[0].minus(1, ChronoUnit.DAYS))
                .platformDetails("Linux/UNIX")
                .placement(Placement.builder().tenancy(Tenancy.DEFAULT).build())
                .build();
        when(ec2.describeInstances(any(DescribeInstancesRequest.class)))
                .thenReturn(DescribeInstancesResponse.builder()
                        .reservations(Reservation.builder().instances(idle).build(),
                                Reservation.builder().instances(busy).build()).build());
        when(ec2.describeInstancesPaginator(any(java.util.function.Consumer.class))).thenReturn(
                new DescribeInstancesIterable(ec2, DescribeInstancesRequest.builder().build()));
        when(cloudWatch.getMetricStatistics(any(GetMetricStatisticsRequest.class))).thenAnswer(invocation -> {
            GetMetricStatisticsRequest request = invocation.getArgument(0);
            boolean cpu = "CPUUtilization".equals(request.metricName());
            boolean busyInstance = request.dimensions().stream()
                    .anyMatch(dimension -> "i-busy".equals(dimension.value()));
            double value = cpu ? (busyInstance ? 50.0 : 0.5) : 0.0;
            return metricResponse(value);
        });

        RuleResult result = new Ec2IdleRule(pricing).scan(metricsContext(ec2, cloudWatch), "us-east-1");

        assertThat(result.findings()).hasSize(1);
        assertThat(result.findings().get(0).resourceId()).isEqualTo("i-idle");
        assertThat(result.findings().get(0).savingsMonthly()).isGreaterThan(BigDecimal.ZERO);
    }

    @Test
    void flagsIdleNatGatewayOnlyWhenTrafficStaysLow() {
        Ec2Client ec2 = mock(Ec2Client.class);
        CloudWatchClient cloudWatch = mock(CloudWatchClient.class);
        Instant[] window = MetricsSupport.observationWindow();
        NatGateway idle = NatGateway.builder().natGatewayId("nat-idle")
                .state(NatGatewayState.AVAILABLE)
                .createTime(window[0].minus(1, ChronoUnit.DAYS)).build();
        NatGateway busy = NatGateway.builder().natGatewayId("nat-busy")
                .state(NatGatewayState.AVAILABLE)
                .createTime(window[0].minus(1, ChronoUnit.DAYS)).build();
        when(ec2.describeNatGateways(any(DescribeNatGatewaysRequest.class)))
                .thenReturn(DescribeNatGatewaysResponse.builder()
                        .natGateways(idle, busy).build());
        when(ec2.describeNatGatewaysPaginator()).thenReturn(
                new DescribeNatGatewaysIterable(ec2, DescribeNatGatewaysRequest.builder().build()));
        when(cloudWatch.getMetricStatistics(any(GetMetricStatisticsRequest.class))).thenAnswer(invocation -> {
            GetMetricStatisticsRequest request = invocation.getArgument(0);
            boolean busyGateway = request.dimensions().stream()
                    .anyMatch(dimension -> "nat-busy".equals(dimension.value()));
            return metricResponse(busyGateway ? 2.0 * 1024 * 1024 : 0.0);
        });

        RuleResult result = new NatIdleRule(pricing).scan(metricsContext(ec2, cloudWatch), "us-east-1");

        assertThat(result.findings()).hasSize(1);
        assertThat(result.findings().get(0).resourceId()).isEqualTo("nat-idle");
        assertThat(result.findings().get(0).savingsMonthly()).isEqualByComparingTo("32.85");
    }

    @Test
    void flagsIdleApplicationLoadBalancerAndSkipsWhenRequestsExist() {
        ElasticLoadBalancingV2Client elbv2 = mock(ElasticLoadBalancingV2Client.class);
        ElasticLoadBalancingClient elb = mock(ElasticLoadBalancingClient.class);
        CloudWatchClient cloudWatch = mock(CloudWatchClient.class);
        Instant[] window = MetricsSupport.observationWindow();
        LoadBalancer idle = LoadBalancer.builder()
                .loadBalancerArn("arn:aws:elasticloadbalancing:us-east-1:123456789012:loadbalancer/app/idle/abc")
                .loadBalancerName("idle")
                .type(LoadBalancerTypeEnum.APPLICATION)
                .state(LoadBalancerState.builder().code(LoadBalancerStateEnum.ACTIVE).build())
                .createdTime(window[0].minus(1, ChronoUnit.DAYS)).build();
        LoadBalancer busy = LoadBalancer.builder()
                .loadBalancerArn("arn:aws:elasticloadbalancing:us-east-1:123456789012:loadbalancer/app/busy/def")
                .loadBalancerName("busy")
                .type(LoadBalancerTypeEnum.APPLICATION)
                .state(LoadBalancerState.builder().code(LoadBalancerStateEnum.ACTIVE).build())
                .createdTime(window[0].minus(1, ChronoUnit.DAYS)).build();
        when(elbv2.describeLoadBalancers(any(software.amazon.awssdk.services.elasticloadbalancingv2.model.DescribeLoadBalancersRequest.class)))
                .thenReturn(software.amazon.awssdk.services.elasticloadbalancingv2.model.DescribeLoadBalancersResponse.builder()
                        .loadBalancers(idle, busy).build());
        when(elbv2.describeLoadBalancersPaginator()).thenReturn(
                new software.amazon.awssdk.services.elasticloadbalancingv2.paginators.DescribeLoadBalancersIterable(
                        elbv2, software.amazon.awssdk.services.elasticloadbalancingv2.model.DescribeLoadBalancersRequest.builder().build()));
        when(elb.describeLoadBalancers(any(DescribeLoadBalancersRequest.class)))
                .thenReturn(DescribeLoadBalancersResponse.builder().build());
        when(elb.describeLoadBalancersPaginator()).thenReturn(
                new software.amazon.awssdk.services.elasticloadbalancing.paginators.DescribeLoadBalancersIterable(
                        elb, DescribeLoadBalancersRequest.builder().build()));
        when(cloudWatch.getMetricStatistics(any(GetMetricStatisticsRequest.class))).thenAnswer(invocation -> {
            GetMetricStatisticsRequest request = invocation.getArgument(0);
            boolean busyBalancer = request.dimensions().stream()
                    .anyMatch(dimension -> dimension.value().contains("busy"));
            return metricResponse(busyBalancer ? 5.0 : 0.0);
        });

        RuleResult result = new LoadBalancerIdleRule(pricing)
                .scan(lbContext(elbv2, elb, cloudWatch), "us-east-1");

        assertThat(result.findings()).hasSize(1);
        assertThat(result.findings().get(0).resourceId()).isEqualTo("app/idle/abc");
        assertThat(result.findings().get(0).savingsMonthly()).isEqualByComparingTo("16.43");
    }

    private static void mockVolumes(Ec2Client ec2, Volume... volumes) {
        when(ec2.describeVolumes(any(DescribeVolumesRequest.class)))
                .thenReturn(DescribeVolumesResponse.builder().volumes(volumes).build());
        when(ec2.describeVolumesPaginator()).thenReturn(
                new DescribeVolumesIterable(ec2, DescribeVolumesRequest.builder().build()));
    }

    private static GetMetricStatisticsResponse metricResponse(double value) {
        Instant start = MetricsSupport.observationWindow()[0];
        List<Datapoint> points = new ArrayList<>();
        for (int day = 0; day < MetricsSupport.OBSERVATION_DAYS; day++) {
            points.add(Datapoint.builder()
                    .timestamp(start.plus(day, ChronoUnit.DAYS))
                    .maximum(value)
                    .sum(value)
                    .sampleCount(288.0)
                    .build());
        }
        return GetMetricStatisticsResponse.builder().datapoints(points).build();
    }

    private static PricingService pricing() {
        AppProperties properties = new AppProperties();
        properties.setPriceTable("classpath:prices.json");
        return new PricingService(properties, new DefaultResourceLoader(), new ObjectMapper());
    }

    private static AwsRegionContext ec2Context(Ec2Client ec2) {
        return new AwsRegionContext(AwsBasicCredentials.create("access", "secret"), "us-east-1", null) {
            @Override
            public Ec2Client ec2() {
                return ec2;
            }
        };
    }

    private static AwsRegionContext metricsContext(Ec2Client ec2, CloudWatchClient cloudWatch) {
        return new AwsRegionContext(AwsBasicCredentials.create("access", "secret"), "us-east-1", null) {
            @Override
            public Ec2Client ec2() {
                return ec2;
            }

            @Override
            public CloudWatchClient cloudWatch() {
                return cloudWatch;
            }
        };
    }

    private static AwsRegionContext logsContext(CloudWatchLogsClient logs) {
        return new AwsRegionContext(AwsBasicCredentials.create("access", "secret"), "us-east-1", null) {
            @Override
            public CloudWatchLogsClient logs() {
                return logs;
            }
        };
    }

    private static AwsRegionContext rdsContext(RdsClient rds) {
        return new AwsRegionContext(AwsBasicCredentials.create("access", "secret"), "us-east-1", null) {
            @Override
            public RdsClient rds() {
                return rds;
            }
        };
    }

    private static AwsRegionContext lbContext(ElasticLoadBalancingV2Client elbv2,
                                              ElasticLoadBalancingClient elb,
                                              CloudWatchClient cloudWatch) {
        return new AwsRegionContext(AwsBasicCredentials.create("access", "secret"), "us-east-1", null) {
            @Override
            public ElasticLoadBalancingV2Client elbv2() {
                return elbv2;
            }

            @Override
            public ElasticLoadBalancingClient elb() {
                return elb;
            }

            @Override
            public CloudWatchClient cloudWatch() {
                return cloudWatch;
            }
        };
    }
}
