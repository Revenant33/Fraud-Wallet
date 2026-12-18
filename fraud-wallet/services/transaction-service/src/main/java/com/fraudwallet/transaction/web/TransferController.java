package com.fraudwallet.transaction.web;

import java.net.URI;
import java.util.UUID;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.fraudwallet.transaction.domain.Transfer;
import com.fraudwallet.transaction.domain.TransferNotFoundException;
import com.fraudwallet.transaction.security.CallerIdentity;
import com.fraudwallet.transaction.security.GatewayAuthFilter;
import com.fraudwallet.transaction.service.AccountAccess;
import com.fraudwallet.transaction.service.IdempotencyKeys;
import com.fraudwallet.transaction.service.TransferOutcome;
import com.fraudwallet.transaction.service.TransferService;

import jakarta.validation.Valid;

/**
 * Every endpoint acts for the logged-in user (the caller). A transfer can only start from an
 * account the caller owns, and the caller can only read transfers and histories of accounts
 * they own. Anything else looks like "not found".
 */
@RestController
@RequestMapping("/api/transfers")
public class TransferController {

    private final TransferService transferService;
    private final AccountAccess access;

    public TransferController(TransferService transferService, AccountAccess access) {
        this.transferService = transferService;
        this.access = access;
    }

    /**
     * 201 when the transfer is new, 200 when the Idempotency-Key was already known (a retry).
     * Look at {@code status} in the body: it may still be PENDING or DEBITED if account-service
     * was unreachable. Send the same request again later to resume, or let the recovery job do it.
     */
    @PostMapping
    public ResponseEntity<TransferResponse> create(
            @RequestAttribute(GatewayAuthFilter.CALLER_ATTRIBUTE) CallerIdentity caller,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @Valid @RequestBody CreateTransferRequest request) {
        // Only the owner may spend from an account.
        access.requireOwner(request.fromAccountId(), caller.userId());

        // The key is private to the caller: another user's identical key is a different transfer.
        String scopedKey = IdempotencyKeys.scopedTo(caller.userId(), idempotencyKey);

        TransferOutcome outcome = transferService.create(
                scopedKey, request.fromAccountId(), request.toAccountId(), request.amount());
        TransferResponse body = TransferResponse.from(outcome.transfer());
        if (outcome.created()) {
            return ResponseEntity.created(URI.create("/api/transfers/" + body.id())).body(body);
        }
        return ResponseEntity.ok(body);
    }

    /** Visible to the owner of the sending account and to the owner of the receiving account. */
    @GetMapping("/{id}")
    public TransferResponse get(@PathVariable("id") UUID id,
                                @RequestAttribute(GatewayAuthFilter.CALLER_ATTRIBUTE) CallerIdentity caller) {
        Transfer transfer = transferService.get(id);
        UUID user = caller.userId();
        if (!access.owns(transfer.getFromAccountId(), user) && !access.owns(transfer.getToAccountId(), user)) {
            throw new TransferNotFoundException();
        }
        return TransferResponse.from(transfer);
    }

    /** The history of one of the caller's accounts, newest first. */
    @GetMapping
    public TransferPage list(@RequestAttribute(GatewayAuthFilter.CALLER_ATTRIBUTE) CallerIdentity caller,
                             @RequestParam("accountId") UUID accountId,
                             @RequestParam(name = "page", defaultValue = "0") int page,
                             @RequestParam(name = "size", defaultValue = "20") int size) {
        access.requireOwner(accountId, caller.userId());
        return TransferPage.from(transferService.listForAccount(accountId, page, size));
    }
}
