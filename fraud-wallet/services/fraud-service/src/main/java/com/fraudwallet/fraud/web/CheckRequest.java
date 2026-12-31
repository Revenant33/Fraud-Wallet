package com.fraudwallet.fraud.web;

import java.math.BigDecimal;
import java.util.UUID;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;

/**
 * The transfer about to happen, as transaction-service describes it. {@code transferId} lets us open
 * a case that points to the transfer if we hold it; it is optional, so a check without it still works.
 */
public record CheckRequest(
        @NotNull UUID fromAccountId,
        @NotNull UUID toAccountId,
        @NotNull @DecimalMin("0.01") @Digits(integer = 17, fraction = 2) BigDecimal amount,
        UUID transferId
) {
}
