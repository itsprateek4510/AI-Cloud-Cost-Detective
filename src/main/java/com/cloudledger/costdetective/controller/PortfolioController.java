package com.cloudledger.costdetective.controller;

import com.cloudledger.costdetective.dto.PortfolioDtos.*;
import com.cloudledger.costdetective.security.AppUserPrincipal;
import com.cloudledger.costdetective.service.PortfolioService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

@RestController
@Validated
public class PortfolioController {

    private final PortfolioService portfolio;

    public PortfolioController(PortfolioService portfolio) {
        this.portfolio = portfolio;
    }

    @GetMapping("/portfolio")
    public PortfolioResponse portfolio(@AuthenticationPrincipal AppUserPrincipal user) {
        return portfolio.portfolio(user.id());
    }

    @GetMapping("/opportunities")
    public OpportunitiesResponse opportunities(@AuthenticationPrincipal AppUserPrincipal user,
                                                @RequestParam(required = false) String status,
                                                @RequestParam(required = false) String severity,
                                                @RequestParam(defaultValue = "")
                                                @Size(max = 200) String search,
                                                @RequestParam(defaultValue = "20")
                                                @Min(1) @Max(100) int limit,
                                                @RequestParam(defaultValue = "0") @Min(0) int offset) {
        return portfolio.opportunities(user.id(), status, severity, search, limit, offset);
    }

    @PutMapping("/findings/{findingId}/review")
    public ReviewResponse review(@AuthenticationPrincipal AppUserPrincipal user,
                                 @PathVariable Long findingId,
                                 @Valid @RequestBody ReviewUpdateRequest request) {
        return portfolio.updateReview(user.id(), findingId, request);
    }

    @GetMapping(value = "/portfolio/brief", produces = MediaType.TEXT_PLAIN_VALUE)
    public ResponseEntity<String> brief(@AuthenticationPrincipal AppUserPrincipal user) {
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType("text/plain; charset=utf-8"))
                .header("Content-Disposition", "attachment; filename=\"cloudledger-executive-brief.txt\"")
                .header("Cache-Control", "no-store")
                .body(portfolio.executiveBrief(user.id()));
    }
}
