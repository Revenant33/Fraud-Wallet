package com.fraudwallet.transaction.web;

import java.math.BigDecimal;
import java.util.UUID;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;

/**
 * Body of POST /api/transfers. The idempotency key is a header, not a field, as is usual for
 * this pattern.
 */
public record CreateTransferRequest(
        @NotNull(message = "is required") UUID fromAccountId,
        @NotNull(message = "is required") UUID toAccountId,
        @NotNull(message = "is required")
        @DecimalMin(value = "0.01", message = "must be at least 0.01")
        @DecimalMax(value = "1000000.00", message = "must be at most 1000000.00")
        @Digits(integer = 7, fraction = 2, message = "must have at most 2 decimals")
        BigDecimal amount
) {
}
