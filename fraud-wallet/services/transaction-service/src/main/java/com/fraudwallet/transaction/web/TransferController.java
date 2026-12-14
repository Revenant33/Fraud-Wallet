package com.fraudwallet.transaction.web;

import java.net.URI;
import java.util.UUID;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import com.fraudwallet.transaction.service.TransferOutcome;
import com.fraudwallet.transaction.service.TransferService;

import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/transfers")
public class TransferController {

    private final TransferService transferService;

    public TransferController(TransferService transferService) {
        this.transferService = transferService;
    }

    /**
     * 201 when the transfer is new, 200 when the Idempotency-Key was already known (a retry).
     * Look at {@code status} in the body: it may still be PENDING or DEBITED if account-service
     * was unreachable. Send the same request again later to resume.
     */
    @PostMapping
    public ResponseEntity<TransferResponse> create(@RequestHeader("Idempotency-Key") String idempotencyKey,
                                                   @Valid @RequestBody CreateTransferRequest request) {
        TransferOutcome outcome = transferService.create(
                idempotencyKey, request.fromAccountId(), request.toAccountId(), request.amount());
        TransferResponse body = TransferResponse.from(outcome.transfer());
        if (outcome.created()) {
            return ResponseEntity.created(URI.create("/api/transfers/" + body.id())).body(body);
        }
        return ResponseEntity.ok(body);
    }

    @GetMapping
    public TransferPage list(@RequestParam("accountId") UUID accountId,
                             @RequestParam(name = "page", defaultValue = "0") int page,
                             @RequestParam(name = "size", defaultValue = "20") int size) {
        return TransferPage.from(transferService.listForAccount(accountId, page, size));
    }
    @GetMapping("/{id}")
    public TransferResponse get(@PathVariable("id") UUID id) {
        return TransferResponse.from(transferService.get(id));
    }
}
