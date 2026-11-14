package com.fraudwallet.account.web;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import com.fraudwallet.account.domain.Account;
import com.fraudwallet.account.domain.AccountStatus;

/**
 * What the API returns for an account. Only the fields we choose to expose.
 */
public record AccountResponse(
        UUID id,
        UUID ownerId,
        String accountNumber,
        String currency,
        BigDecimal balance,
        AccountStatus status,
        Instant createdAt
) {

    public static AccountResponse from(Account account) {
        return new AccountResponse(
                account.getId(),
                account.getOwnerId(),
                account.getAccountNumber(),
                account.getCurrency(),
                account.getBalance(),
                account.getStatus(),
                account.getCreatedAt());
    }
}
