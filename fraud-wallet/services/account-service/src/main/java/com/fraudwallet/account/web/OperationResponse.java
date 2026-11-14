package com.fraudwallet.account.web;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import com.fraudwallet.account.domain.AccountOperation;
import com.fraudwallet.account.domain.OperationType;

/**
 * Result of a debit or credit. For a replay, every field except {@code replayed} is the
 * original answer, including the balance as it was right after the first application.
 */
public record OperationResponse(
        UUID operationId,
        UUID accountId,
        OperationType type,
        BigDecimal amount,
        BigDecimal balanceAfter,
        Instant createdAt,
        boolean replayed
) {

    public static OperationResponse from(AccountOperation operation, boolean replayed) {
        return new OperationResponse(
                operation.getOperationId(),
                operation.getAccountId(),
                operation.getType(),
                operation.getAmount(),
                operation.getBalanceAfter(),
                operation.getCreatedAt(),
                replayed);
    }
}
