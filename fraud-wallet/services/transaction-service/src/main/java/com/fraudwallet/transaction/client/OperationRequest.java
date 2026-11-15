package com.fraudwallet.transaction.client;

import java.math.BigDecimal;
import java.util.UUID;

/** Body of POST /internal/accounts/{id}/debit and /credit on account-service. */
public record OperationRequest(UUID operationId, BigDecimal amount) {
}
