package com.fraudwallet.account.web;

import java.math.BigDecimal;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;

/**
 * What a client may send to open an account. It is a DTO (data transfer object): the API
 * contract is this class, not the database entity, so a client can never set fields such
 * as the balance, the status or the owner directly. The owner is always the logged-in user,
 * taken from the gateway's headers, never from the request body.
 *
 * @param initialDeposit optional. Demo shortcut standing for money arriving from outside the
 *                       bank, which is out of scope. A known limitation to state in the report.
 */
public record CreateAccountRequest(

        @DecimalMin(value = "0.00", message = "initialDeposit cannot be negative")
        @DecimalMax(value = "1000000.00", message = "initialDeposit cannot exceed 1000000.00")
        @Digits(integer = 15, fraction = 2, message = "initialDeposit must be an amount with at most 2 decimals")
        BigDecimal initialDeposit
) {
}
