package com.cloudledger.costdetective.controller;

import com.cloudledger.costdetective.dto.AutomationDtos.*;
import com.cloudledger.costdetective.security.AppUserPrincipal;
import com.cloudledger.costdetective.service.AutomationService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/accounts/{accountId}")
@Validated
public class AutomationController {

    private final AutomationService automations;

    public AutomationController(AutomationService automations) {
        this.automations = automations;
    }

    @GetMapping("/automation")
    public PreferencesResponse preferences(@AuthenticationPrincipal AppUserPrincipal user,
                                           @PathVariable Long accountId) {
        return automations.preferences(user.id(), accountId);
    }

    @PutMapping("/automation")
    public PreferencesResponse save(@AuthenticationPrincipal AppUserPrincipal user,
                                    @PathVariable Long accountId,
                                    @Valid @RequestBody PreferencesUpdateRequest request) {
        return automations.savePreferences(user.id(), accountId, request);
    }

    @GetMapping("/schedule-runs")
    public RunHistoryResponse history(@AuthenticationPrincipal AppUserPrincipal user,
                                      @PathVariable Long accountId,
                                      @RequestParam(defaultValue = "20") @Min(1) @Max(100) int limit,
                                      @RequestParam(defaultValue = "0") @Min(0) int offset) {
        return automations.history(user.id(), accountId, limit, offset);
    }

    @GetMapping("/cost-alerts")
    public Map<String, Object> costAlerts(@AuthenticationPrincipal AppUserPrincipal user,
                                          @PathVariable Long accountId) {
        return automations.costAlerts(user.id(), accountId);
    }
}
