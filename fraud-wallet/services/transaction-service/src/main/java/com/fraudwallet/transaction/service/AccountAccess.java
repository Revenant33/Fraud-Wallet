package com.fraudwallet.transaction.service;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.springframework.stereotype.Service;

import com.fraudwallet.transaction.client.AccountClient;
import com.fraudwallet.transaction.client.AccountSummary;
import com.fraudwallet.transaction.domain.AccountAccessDeniedException;

/**
 * Answers "does this user own this account?" by asking account-service.
 *
 * The owner of an account never changes, so a known owner is remembered (up to a few thousand
 * accounts). That keeps transfers between known accounts working, and recoverable, while
 * account-service is down. For an account we have never seen, an outage means we cannot verify
 * and the caller gets "try again later": we never accept a transfer we could not check.
 * "Not found" answers are not remembered.
 */
@Service
public class AccountAccess {

    private static final int MAX_REMEMBERED = 10_000;

    private final AccountClient accounts;

    /** Least recently used accounts are forgotten first. */
    private final Map<UUID, UUID> owners = Collections.synchronizedMap(new LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<UUID, UUID> eldest) {
            return size() > MAX_REMEMBERED;
        }
    });

    public AccountAccess(AccountClient accounts) {
        this.accounts = accounts;
    }

    /** True if the account exists and belongs to the user. Throws if account-service cannot answer. */
    public boolean owns(UUID accountId, UUID userId) {
        UUID owner = owners.get(accountId);
        if (owner == null) {
            Optional<AccountSummary> summary = accounts.findAccount(accountId);
            if (summary.isEmpty()) {
                return false;
            }
            owner = summary.get().ownerId();
            owners.put(accountId, owner);
        }
        return owner.equals(userId);
    }

    public void requireOwner(UUID accountId, UUID userId) {
        if (!owns(accountId, userId)) {
            throw new AccountAccessDeniedException(accountId);
        }
    }
}
