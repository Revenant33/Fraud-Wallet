package com.fraudwallet.transaction.domain;

import java.util.UUID;

/**
 * The caller does not own the account, or the account does not exist. Both cases look the same
 * to the outside, so nobody can probe which account ids are in use.
 */
public class AccountAccessDeniedException extends RuntimeException {

    public AccountAccessDeniedException(UUID accountId) {
        // This message goes to the logs only; the HTTP response stays generic.
        super("Caller has no access to account " + accountId);
    }
}
