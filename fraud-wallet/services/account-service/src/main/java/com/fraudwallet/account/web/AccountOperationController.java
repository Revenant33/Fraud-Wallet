package com.fraudwallet.account.web;

import java.util.UUID;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.fraudwallet.account.domain.OperationType;
import com.fraudwallet.account.service.AccountOperationService;
import com.fraudwallet.account.service.AccountService;
import com.fraudwallet.account.service.OperationOutcome;

import jakarta.validation.Valid;

/**
 * Internal API: called by other services (transaction-service), never by customers.
 * That is why it lives under /internal. The gateway will not route this prefix, and
 * service-to-service authentication arrives in phase 3.
 */
@RestController
@RequestMapping("/internal/accounts/{accountId}")
public class AccountOperationController {

    private final AccountOperationService operationService;
    private final AccountService accountService;

    public AccountOperationController(AccountOperationService operationService, AccountService accountService) {
        this.operationService = operationService;
        this.accountService = accountService;
    }

    /** Who owns this account and is it usable. Lets transaction-service check ownership. */
    @GetMapping
    public AccountSummaryResponse summary(@PathVariable("accountId") UUID accountId) {
        return AccountSummaryResponse.from(accountService.get(accountId));
    }

    @PostMapping("/debit")
    public OperationResponse debit(@PathVariable("accountId") UUID accountId,
                                   @Valid @RequestBody OperationRequest request) {
        return execute(accountId, request, OperationType.DEBIT);
    }

    @PostMapping("/credit")
    public OperationResponse credit(@PathVariable("accountId") UUID accountId,
                                    @Valid @RequestBody OperationRequest request) {
        return execute(accountId, request, OperationType.CREDIT);
    }

    /** Fraud-service blocks the account's outgoing payments. Answers with the new status. */
    @PostMapping("/freeze")
    public AccountSummaryResponse freeze(@PathVariable("accountId") UUID accountId) {
        return AccountSummaryResponse.from(accountService.freeze(accountId));
    }

    /** Fraud-service lifts the block (false alarm). */
    @PostMapping("/unfreeze")
    public AccountSummaryResponse unfreeze(@PathVariable("accountId") UUID accountId) {
        return AccountSummaryResponse.from(accountService.unfreeze(accountId));
    }

    private OperationResponse execute(UUID accountId, OperationRequest request, OperationType type) {
        OperationOutcome outcome = operationService.apply(accountId, request.operationId(), type, request.amount());
        return OperationResponse.from(outcome.operation(), outcome.replayed());
    }
}
