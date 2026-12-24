package com.fraudwallet.fraud.web;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;

/** The event transaction-service sends when a transfer completes (docs/events/transfer-completed.md). */
public record TransferCompletedRequest(
        @NotNull Integer schemaVersion,
        @NotNull UUID transferId,
        @NotNull UUID fromAccountId,
        @NotNull UUID toAccountId,
        @NotNull @DecimalMin("0.01") @Digits(integer = 17, fraction = 2) BigDecimal amount,
        @NotNull Instant occurredAt
) {
}
