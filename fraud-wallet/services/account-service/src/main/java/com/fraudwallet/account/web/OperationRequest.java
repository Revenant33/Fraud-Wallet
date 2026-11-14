package com.fraudwallet.account.web;

import java.math.BigDecimal;
import java.util.UUID;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;

/**
 * Body of a debit or credit call.
 *
 * @param operationId idempotency key, chosen by the caller. Sending the same id again never
 *                    moves money twice.
 * @param amount      strictly positive, at most 2 decimals
 */
public record OperationRequest(

        @NotNull(message = "operationId is required")
        UUID operationId,

        @NotNull(message = "amount is required")
        @DecimalMin(value = "0.01", message = "amount must be at least 0.01")
        @DecimalMax(value = "1000000.00", message = "amount cannot exceed 1000000.00")
        @Digits(integer = 15, fraction = 2, message = "amount must have at most 2 decimals")
        BigDecimal amount
) {
}
