package com.fraudwallet.transaction.client;

import java.math.BigDecimal;
import java.util.UUID;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * What account-service answers to a debit or credit. We only keep what we use and ignore the
 * rest, so account-service can add fields without breaking us (a "tolerant reader").
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record OperationResult(UUID operationId, UUID accountId, String type,
                              BigDecimal amount, BigDecimal balanceAfter, boolean replayed) {
}
