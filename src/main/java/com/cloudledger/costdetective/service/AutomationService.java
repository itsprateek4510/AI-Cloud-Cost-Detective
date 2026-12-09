package com.cloudledger.costdetective.service;

import com.cloudledger.costdetective.aws.AwsSessionService;
import com.cloudledger.costdetective.config.AppProperties;
import com.cloudledger.costdetective.dto.AutomationDtos.*;
import com.cloudledger.costdetective.exception.ApiException;
import com.cloudledger.costdetective.model.AccountAutomation;
import com.cloudledger.costdetective.model.AwsAccount;
import com.cloudledger.costdetective.model.ScheduledRun;
import com.cloudledger.costdetective.model.User;
import com.cloudledger.costdetective.repository.*;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;

@Service
public class AutomationService {

    private final AwsAccountRepository accounts;
    private final UserRepository users;
    private final AccountAutomationRepository automations;
    private final ScheduledRunRepository runs;
    private final ScanRepository scans;
    private final AuthService authService;
    private final CostService costService;
    private final AppProperties properties;
    private final TransactionTemplate transactionTemplate;
    private final ScheduledRunQueryRepository runQueries;

    public AutomationService(AwsAccountRepository accounts, UserRepository users,
                             AccountAutomationRepository automations, ScheduledRunRepository runs,
                             ScanRepository scans, AuthService authService, CostService costService,
                             AppProperties properties, PlatformTransactionManager transactionManager,
                             ScheduledRunQueryRepository runQueries) {
        this.accounts = accounts;
        this.users = users;
        this.automations = automations;
        this.runs = runs;
        this.scans = scans;
        this.authService = authService;
        this.costService = costService;
        this.properties = properties;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        this.runQueries = runQueries;
    }

    @Transactional(readOnly = true)
    public PreferencesResponse preferences(Long userId, Long accountId) {
        accounts.findByIdAndUserId(accountId, userId)
                .orElseThrow(() -> ApiException.notFound("Account not found"));
        AccountAutomation config = automations.findById(accountId).orElse(null);
        return toResponse(accountId, config, authService.emailAvailable(userId));
    }

    @Transactional
    public PreferencesResponse savePreferences(Long userId, Long accountId, PreferencesUpdateRequest request) {
        AwsAccount account = accounts.findLockedByIdAndUserId(accountId, userId)
                .orElseThrow(() -> ApiException.notFound("Account not found"));
        AccountAutomation config = automations.lockByAccountId(accountId).orElse(null);
        int currentRevision = config == null ? 0 : config.getRevision();
        if (currentRevision != request.expectedRevision()) {
            throw ApiException.conflict("Preferences changed elsewhere. Reload before saving again.");
        }
        boolean emailAvailable = authService.emailAvailable(userId);
        if (request.enabled() && !account.isVerified()) {
            throw ApiException.conflict("Verify this account before enabling scheduled scans");
        }
        if (request.emailReports() && request.enabled() && !emailAvailable) {
            throw ApiException.unavailable(
                    "Email reports require operator SMTP configuration and a verified Google user, not local development login.");
        }

        boolean scheduleChanged = config == null
                || !Objects.equals(config.getEnabled(), request.enabled())
                || !Objects.equals(config.getCadence(), request.cadence())
                || !Objects.equals(config.getWeekday(), request.weekday())
                || !Objects.equals(config.getHourUtc(), request.hourUtc());

        if (config == null) {
            config = new AccountAutomation(accountId);
        }
        config.setEnabled(request.enabled());
        config.setCadence(request.cadence());
        config.setWeekday(request.weekday());
        config.setHourUtc(request.hourUtc());
        config.setEmailReports(request.emailReports());
        config.setBudgetMonthly(request.budgetMonthly());
        config.setBudgetCurrency(request.budgetCurrency());
        config.setChangePercent(request.changePercent());
        config.setMinimumChange(request.minimumChange());
        config.setRevision(request.expectedRevision() + 1);
        if (!request.enabled()) {
            config.setNextRunAt(null);
        } else if (scheduleChanged) {
            config.setNextRunAt(ScheduleCalculator.nextRun(OffsetDateTime.now(ZoneOffset.UTC),
                    request.cadence(), request.weekday(), request.hourUtc()));
        }
        automations.save(config);
        return toResponse(accountId, config, emailAvailable);
    }

    @Transactional(readOnly = true)
    public RunHistoryResponse history(Long userId, Long accountId, int limit, int offset) {
        accounts.findByIdAndUserId(accountId, userId)
                .orElseThrow(() -> ApiException.notFound("Account not found"));
        long total = runs.countByAccountId(accountId);
        List<RunResponse> items = runQueries.history(accountId, limit, offset).stream()
                .map(run -> new RunResponse(run.getId(), run.getScanId(), run.getScheduledFor(),
                        run.getStatus(), run.getDeliveryStatus(), run.getErrorMessage(), run.getCompletedAt()))
                .toList();
        return new RunHistoryResponse(items, total, limit, offset);
    }

    @Transactional
    public Map<String, Object> costAlerts(Long userId, Long accountId) {
        AwsAccount account = accounts.findByIdAndUserId(accountId, userId)
                .orElseThrow(() -> ApiException.notFound("Account not found"));
        if (!account.isVerified()) {
            throw ApiException.conflict("Verify this account before reviewing billing");
        }
        AccountAutomation config = automations.findById(accountId).orElse(null);
        Map<String, Object> costs = costService.getCostData(accountId);
        return CostAnalyzer.toMap(CostAnalyzer.analyze(
                costs,
                config == null ? null : config.getBudgetMonthly(),
                config == null ? "USD" : config.getBudgetCurrency(),
                config == null ? new BigDecimal("20.00") : config.getChangePercent(),
                config == null ? new BigDecimal("10.00") : config.getMinimumChange()));
    }

    /** Creates one ScheduledRun and pending Scan for each due, still-eligible account. */
    public int dispatchDue() {
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        int dispatched = 0;
        for (Long accountId : automations.findDueAccountIds(now)) {
            try {
                Boolean created = transactionTemplate.execute(status -> dispatchOne(accountId, now));
                if (Boolean.TRUE.equals(created)) {
                    dispatched++;
                }
            } catch (org.springframework.dao.DataIntegrityViolationException ex) {
                // Another instance already dispatched this account/slot.
            }
        }
        return dispatched;
    }

    private Boolean dispatchOne(Long accountId, OffsetDateTime now) {
        AwsAccount account = accounts.lockById(accountId).orElse(null);
        User owner = account == null ? null : users.findById(account.getUserId()).orElse(null);
        AccountAutomation config = automations.lockByAccountId(accountId).orElse(null);
        if (!eligible(account, owner) || config == null || !Boolean.TRUE.equals(config.getEnabled())
                || config.getNextRunAt() == null || config.getNextRunAt().isAfter(now)) {
            return false;
        }
        if (runs.existsByAccountIdAndScheduledFor(accountId, config.getNextRunAt())) {
            config.setNextRunAt(ScheduleCalculator.nextRun(now, config.getCadence(),
                    config.getWeekday(), config.getHourUtc()));
            return false;
        }

        ScheduledRun run = new ScheduledRun();
        run.setAccountId(accountId);
        run.setScheduledFor(config.getNextRunAt());
        run.setConfigurationRevision(config.getRevision());
        run.setRoleArn(account.getRoleArn());
        run.setDeliveryStatus(Boolean.TRUE.equals(config.getEmailReports())
                ? ScheduledRun.DELIVERY_PENDING : ScheduledRun.DELIVERY_NOT_REQUESTED);
        config.setNextRunAt(ScheduleCalculator.nextRun(now, config.getCadence(),
                config.getWeekday(), config.getHourUtc()));
        config.setLastDispatchedAt(now);

        boolean active = scans.existsByAccountIdAndStatusIn(accountId, Set.of("pending", "running"));
        if (active) {
            run.setStatus(ScheduledRun.SKIPPED);
            run.setDeliveryStatus(ScheduledRun.DELIVERY_NOT_REQUESTED);
            run.setErrorMessage("A scan is already queued or running for this connection.");
            run.setCompletedAt(now);
        } else {
            var scan = com.cloudledger.costdetective.model.Scan.pending(accountId);
            scans.save(scan);
            run.setScanId(scan.getId());
        }
        runs.save(run);
        return !active;
    }

    public boolean eligible(AwsAccount account, User owner) {
        if (account == null || owner == null || !account.isVerified()) {
            return false;
        }
        var allowed = properties.pilotAllowedEmails();
        return allowed.isEmpty() || allowed.contains(owner.getEmail().toLowerCase(java.util.Locale.ROOT));
    }

    private static PreferencesResponse toResponse(Long accountId, AccountAutomation config, boolean emailAvailable) {
        boolean enabled = config != null && Boolean.TRUE.equals(config.getEnabled());
        return new PreferencesResponse(
                accountId,
                enabled,
                config == null ? "weekly" : config.getCadence(),
                config == null ? 0 : config.getWeekday(),
                config == null ? 9 : config.getHourUtc(),
                config != null && Boolean.TRUE.equals(config.getEmailReports()),
                config == null ? null : config.getBudgetMonthly(),
                config == null ? "USD" : config.getBudgetCurrency(),
                config == null ? new BigDecimal("20.00") : config.getChangePercent(),
                config == null ? new BigDecimal("10.00") : config.getMinimumChange(),
                config == null ? 0 : config.getRevision(),
                config == null ? null : config.getNextRunAt(),
                config == null ? null : config.getLastDispatchedAt(),
                emailAvailable);
    }
}
