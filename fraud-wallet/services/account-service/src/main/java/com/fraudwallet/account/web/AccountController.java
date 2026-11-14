package com.fraudwallet.account.web;

import java.net.URI;
import java.util.List;
import java.util.UUID;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import com.fraudwallet.account.domain.Account;
import com.fraudwallet.account.service.AccountService;

import jakarta.validation.Valid;

/**
 * HTTP layer only: parse and validate the request, call the service, shape the response.
 */
@RestController
@RequestMapping("/api/accounts")
public class AccountController {

    private final AccountService accountService;

    public AccountController(AccountService accountService) {
        this.accountService = accountService;
    }

    @PostMapping
    public ResponseEntity<AccountResponse> create(@Valid @RequestBody CreateAccountRequest request) {
        Account account = accountService.create(request.ownerId(), request.initialDeposit());

        URI location = ServletUriComponentsBuilder.fromCurrentRequest()
                .path("/{id}")
                .buildAndExpand(account.getId())
                .toUri();

        return ResponseEntity.created(location).body(AccountResponse.from(account));
    }

    @GetMapping("/{id}")
    public AccountResponse get(@PathVariable("id") UUID id) {
        return AccountResponse.from(accountService.get(id));
    }

    @GetMapping
    public List<AccountResponse> listByOwner(@RequestParam("ownerId") UUID ownerId) {
        return accountService.listByOwner(ownerId).stream()
                .map(AccountResponse::from)
                .toList();
    }
}
