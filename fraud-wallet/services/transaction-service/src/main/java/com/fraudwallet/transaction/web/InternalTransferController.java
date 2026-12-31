package com.fraudwallet.transaction.web;

import java.util.UUID;

import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.fraudwallet.transaction.service.TransferService;

/**
 * What fraud-service calls when an analyst decides about a held transfer. Service-to-service only:
 * it is under /internal, so the gateway does not route it and the shared secret is required.
 *
 * Both calls are safe to repeat, so fraud-service can retry them if it did not get the answer.
 */
@RestController
@RequestMapping("/internal/transfers")
public class InternalTransferController {

    private final TransferService transferService;

    public InternalTransferController(TransferService transferService) {
        this.transferService = transferService;
    }

    /** Approved: the transfer continues (debit, credit) and the answer shows how far it got. */
    @PostMapping("/{id}/release")
    public TransferResponse release(@PathVariable("id") UUID id) {
        return TransferResponse.from(transferService.release(id));
    }

    /** Rejected: the transfer fails with REJECTED_BY_ANALYST and no money moves. */
    @PostMapping("/{id}/reject")
    public TransferResponse reject(@PathVariable("id") UUID id) {
        return TransferResponse.from(transferService.rejectHeld(id));
    }
}
