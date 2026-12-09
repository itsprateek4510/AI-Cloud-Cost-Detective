package com.cloudledger.costdetective.controller;

import com.cloudledger.costdetective.security.AppUserPrincipal;
import com.cloudledger.costdetective.service.CostService;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/accounts/{accountId}")
public class CostController {

    private final CostService costService;

    public CostController(CostService costService) {
        this.costService = costService;
    }

    @GetMapping("/cost")
    public Map<String, Object> cost(@AuthenticationPrincipal AppUserPrincipal user,
                                    @PathVariable Long accountId) {
        // Ownership is enforced by the cost service loading the account for this user.
        return costService.getCostData(accountId, user.id());
    }
}
