package com.fraudwallet.account.web;

import java.net.URI;
import java.util.List;
import java.util.UUID;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import com.fraudwallet.account.domain.Account;
import com.fraudwallet.account.security.CallerIdentity;
import com.fraudwallet.account.security.GatewayAuthFilter;
import com.fraudwallet.account.service.AccountService;

import jakarta.validation.Valid;

/**
 * HTTP layer only: parse and validate the request, call the service, shape the response.
 * Every endpoint acts on behalf of the logged-in user (the caller), never on an id the
 * client chooses: the owner of a new account is the caller, and the caller can only see
 * their own accounts.
 */
@RestController
@RequestMapping("/api/accounts")
public class AccountController {

    private final AccountService accountService;

    public AccountController(AccountService accountService) {
        this.accountService = accountService;
    }

    @PostMapping
    public ResponseEntity<AccountResponse> create(
            @RequestAttribute(GatewayAuthFilter.CALLER_ATTRIBUTE) CallerIdentity caller,
            @Valid @RequestBody CreateAccountRequest request) {
        Account account = accountService.create(caller.userId(), request.initialDeposit());

        URI location = ServletUriComponentsBuilder.fromCurrentRequest()
                .path("/{id}")
                .buildAndExpand(account.getId())
                .toUri();

        return ResponseEntity.created(location).body(AccountResponse.from(account));
    }

    @GetMapping("/{id}")
    public AccountResponse get(@PathVariable("id") UUID id,
                               @RequestAttribute(GatewayAuthFilter.CALLER_ATTRIBUTE) CallerIdentity caller) {
        return AccountResponse.from(accountService.getForOwner(id, caller.userId()));
    }

    /** The caller's own accounts. There is no way to ask for someone else's. */
    @GetMapping
    public List<AccountResponse> listMine(
            @RequestAttribute(GatewayAuthFilter.CALLER_ATTRIBUTE) CallerIdentity caller) {
        return accountService.listByOwner(caller.userId()).stream()
                .map(AccountResponse::from)
                .toList();
    }
}
