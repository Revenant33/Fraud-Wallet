package com.fraudwallet.account.web;

import java.util.UUID;

import com.fraudwallet.account.domain.Account;
import com.fraudwallet.account.domain.AccountStatus;

/**
 * What other services may learn about an account: who owns it and whether it is usable.
 * No balance, no account number.
 */
public record AccountSummaryResponse(UUID id, UUID ownerId, AccountStatus status) {

    public static AccountSummaryResponse from(Account account) {
        return new AccountSummaryResponse(account.getId(), account.getOwnerId(), account.getStatus());
    }
}
