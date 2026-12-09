package com.cloudledger.costdetective.service;

import com.cloudledger.costdetective.config.AppProperties;
import com.cloudledger.costdetective.dto.ReportDtos.AiReportResponse;
import com.cloudledger.costdetective.model.AwsAccount;
import com.cloudledger.costdetective.model.Finding;
import com.cloudledger.costdetective.model.Scan;
import com.cloudledger.costdetective.model.User;
import com.cloudledger.costdetective.model.WeeklyDelivery;
import com.cloudledger.costdetective.repository.AwsAccountRepository;
import com.cloudledger.costdetective.repository.FindingRepository;
import com.cloudledger.costdetective.repository.ScanRepository;
import com.cloudledger.costdetective.repository.UserRepository;
import com.cloudledger.costdetective.repository.WeeklyDeliveryRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class WeeklyDeliveryServiceTest {

    @Autowired
    private WeeklyDeliveryService service;
    @Autowired
    private AppProperties properties;
    @Autowired
    private UserRepository users;
    @Autowired
    private AwsAccountRepository accounts;
    @Autowired
    private ScanRepository scans;
    @Autowired
    private FindingRepository findings;
    @Autowired
    private WeeklyDeliveryRepository deliveries;

    @MockitoBean
    private ReportSender sender;
    @MockitoBean
    private ReportService reportService;
    @MockitoBean
    private CostService costService;

    private User owner;
    private AwsAccount account;

    @BeforeEach
    void setUp() {
        owner = users.saveAndFlush(new User("google-" + UUID.randomUUID(), "owner@example.test"));
        account = new AwsAccount();
        account.setUserId(owner.getId());
        account.setRoleArn("arn:aws:iam::123456789012:role/cost-detective");
        account.setExternalId(UUID.randomUUID().toString());
        account.setVerifiedAt(OffsetDateTime.now(ZoneOffset.UTC));
        account = accounts.saveAndFlush(account);

        properties.setDeliveryChannel("email");
        properties.setDeliveryUserIds(String.valueOf(owner.getId()));
        when(sender.configured("email")).thenReturn(true);
        when(sender.configured("slack")).thenReturn(false);
        when(costService.getCostData(anyLong())).thenReturn(Map.of("available", false));
        when(reportService.generate(anyLong(), anyLong()))
                .thenReturn(new AiReportResponse(0L, true, null));
    }

    @AfterEach
    void tearDown() {
        properties.setDeliveryChannel("none");
        properties.setDeliveryUserIds("");
    }

    @Test
    void dispatchesOneScanAndDeliveryPerAccountWeek() {
        OffsetDateTime wednesday = OffsetDateTime.of(2026, 12, 9, 10, 0, 0, 0, ZoneOffset.UTC);

        assertThat(service.configured()).isTrue();
        assertThat(service.dispatchWeekly(wednesday)).isEqualTo(1);

        WeeklyDelivery delivery = deliveries.findAll().get(0);
        assertThat(delivery.getWeekStart()).isEqualTo(LocalDate.of(2026, 12, 7));
        assertThat(delivery.getChannel()).isEqualTo("email");
        assertThat(delivery.getStatus()).isEqualTo("pending");
        Scan scan = scans.findById(delivery.getScanId()).orElseThrow();
        assertThat(scan.getStatus()).isEqualTo(Scan.PENDING);

        assertThat(service.dispatchWeekly(wednesday)).isZero();
    }

    @Test
    void doesNotDispatchWhenAnActiveScanExistsOrDeliveryIsUnconfigured() {
        scans.saveAndFlush(Scan.pending(account.getId()));
        assertThat(service.dispatchWeekly(OffsetDateTime.now(ZoneOffset.UTC))).isZero();
        assertThat(deliveries.count()).isZero();

        scans.deleteAll();
        properties.setDeliveryUserIds("999999");
        assertThat(service.dispatchWeekly(OffsetDateTime.now(ZoneOffset.UTC))).isZero();
        assertThat(deliveries.count()).isZero();
    }

    @Test
    void sendsACompletedWeeklyReportAndMarksItSent() {
        Scan scan = completedScan();
        Finding finding = new Finding();
        finding.setScanId(scan.getId());
        finding.setRuleId("ebs_unattached");
        finding.setResourceId("vol-0123456789abcdef0");
        finding.setResourceType("ebs");
        finding.setRegion("us-east-1");
        finding.setSeverity("medium");
        finding.setTitle("Unattached EBS volume");
        finding.setDescription("Not attached.");
        finding.setSavingsMonthly(new BigDecimal("8.00"));
        findings.saveAndFlush(finding);
        WeeklyDelivery delivery = pendingDelivery(scan);

        assertThat(service.deliverPending()).isEqualTo(1);

        verify(sender).send(eq("email"), eq(owner.getEmail()),
                eq("Your weekly AWS Cost Detective report"),
                org.mockito.ArgumentMatchers.contains("Unattached EBS volume"));
        WeeklyDelivery stored = deliveries.findById(delivery.getId()).orElseThrow();
        assertThat(stored.getStatus()).isEqualTo("sent");
        assertThat(stored.getSentAt()).isNotNull();
    }

    @Test
    void waitsForTheScanToFinishBeforeSending() {
        Scan scan = Scan.pending(account.getId());
        scans.saveAndFlush(scan);
        WeeklyDelivery delivery = pendingDelivery(scan);

        assertThat(service.deliver(delivery.getId())).isFalse();

        verify(sender, never()).send(anyString(), anyString(), anyString(), anyString());
        assertThat(deliveries.findById(delivery.getId()).orElseThrow().getStatus()).isEqualTo("pending");
    }

    @Test
    void recordsTerminalFailureWithoutRetrying() {
        Scan scan = completedScan();
        WeeklyDelivery delivery = pendingDelivery(scan);
        org.mockito.Mockito.doThrow(new IllegalStateException("transport down"))
                .when(sender).send(anyString(), anyString(), anyString(), anyString());

        assertThat(service.deliver(delivery.getId())).isFalse();

        WeeklyDelivery stored = deliveries.findById(delivery.getId()).orElseThrow();
        assertThat(stored.getStatus()).isEqualTo("failed");
        assertThat(stored.getErrorMessage()).contains("No automatic retry");
        verify(sender).send(anyString(), anyString(), anyString(), anyString());
    }

    @Test
    void dispatchTimeMatchesTheConfiguredUtcMinute() {
        properties.getWeeklyReport().setDay(0);
        properties.getWeeklyReport().setHour(9);
        properties.getWeeklyReport().setMinute(0);

        assertThat(service.isDispatchTime(
                OffsetDateTime.of(2026, 12, 7, 9, 0, 0, 0, ZoneOffset.UTC))).isTrue();
        assertThat(service.isDispatchTime(
                OffsetDateTime.of(2026, 12, 7, 9, 1, 0, 0, ZoneOffset.UTC))).isFalse();
        assertThat(service.isDispatchTime(
                OffsetDateTime.of(2026, 12, 8, 9, 0, 0, 0, ZoneOffset.UTC))).isFalse();
    }

    private Scan completedScan() {
        Scan scan = new Scan();
        scan.setAccountId(account.getId());
        scan.setStatus(Scan.COMPLETED);
        scan.setProgress(100);
        scan.setCompletedAt(OffsetDateTime.now(ZoneOffset.UTC));
        return scans.saveAndFlush(scan);
    }

    private WeeklyDelivery pendingDelivery(Scan scan) {
        WeeklyDelivery delivery = new WeeklyDelivery();
        delivery.setAccountId(account.getId());
        delivery.setScanId(scan.getId());
        delivery.setWeekStart(LocalDate.of(2026, 12, 7));
        delivery.setChannel("email");
        delivery.setStatus("pending");
        return deliveries.saveAndFlush(delivery);
    }
}
