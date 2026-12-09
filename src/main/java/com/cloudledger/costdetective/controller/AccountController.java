package com.cloudledger.costdetective.controller;

import com.cloudledger.costdetective.dto.AccountDtos.*;
import com.cloudledger.costdetective.security.AppUserPrincipal;
import com.cloudledger.costdetective.service.AccountService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/accounts")
public class AccountController {

    private final AccountService accounts;

    public AccountController(AccountService accounts) {
        this.accounts = accounts;
    }

    @GetMapping
    public List<AccountResponse> list(@AuthenticationPrincipal AppUserPrincipal user) {
        return accounts.list(user.id());
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public AccountCreatedResponse create(@AuthenticationPrincipal AppUserPrincipal user,
                                         @Valid @RequestBody CreateAccountRequest request) {
        return accounts.create(user.id(), request.roleArn());
    }

    @PostMapping("/verify")
    public AccountVerifiedResponse verify(@AuthenticationPrincipal AppUserPrincipal user,
                                          @Valid @RequestBody VerifyAccountRequest request) {
        return accounts.verify(user.id(), request);
    }
}
