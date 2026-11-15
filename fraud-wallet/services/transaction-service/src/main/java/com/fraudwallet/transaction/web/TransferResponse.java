package com.fraudwallet.transaction.web;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import com.fraudwallet.transaction.domain.Transfer;
import com.fraudwallet.transaction.domain.TransferStatus;

/**
 * What the client sees. Technical details of failures (lastError, attempts) stay in the
 * database and the logs: they could reveal how our internals are wired.
 */
public record TransferResponse(
        UUID id,
        UUID fromAccountId,
        UUID toAccountId,
        BigDecimal amount,
        TransferStatus status,
        String failureCode,
        Instant createdAt,
        Instant updatedAt
) {

    public static TransferResponse from(Transfer transfer) {
        return new TransferResponse(
                transfer.getId(),
                transfer.getFromAccountId(),
                transfer.getToAccountId(),
                transfer.getAmount(),
                transfer.getStatus(),
                transfer.getFailureCode(),
                transfer.getCreatedAt(),
                transfer.getUpdatedAt());
    }
}
