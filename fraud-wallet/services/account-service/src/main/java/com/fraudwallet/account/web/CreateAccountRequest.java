package com.fraudwallet.account.web;

import java.math.BigDecimal;
import java.util.UUID;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;

/**
 * What a client may send to open an account. It is a DTO (data transfer object): the API
 * contract is this class, not the database entity, so a client can never set fields such
 * as the balance or the status directly.
 *
 * @param ownerId        who owns the account. Temporary: once Keycloak arrives (phase 3) the
 *                       owner comes from the login token instead of the request body.
 * @param initialDeposit optional. Demo shortcut standing for money arriving from outside the
 *                       bank, which is out of scope. Phase 3 restricts it to administrators.
 */
public record CreateAccountRequest(

        @NotNull(message = "ownerId is required")
        UUID ownerId,

        @DecimalMin(value = "0.00", message = "initialDeposit cannot be negative")
        @DecimalMax(value = "1000000.00", message = "initialDeposit cannot exceed 1000000.00")
        @Digits(integer = 15, fraction = 2, message = "initialDeposit must be an amount with at most 2 decimals")
        BigDecimal initialDeposit
) {
}
