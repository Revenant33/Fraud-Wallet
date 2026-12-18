package com.fraudwallet.transaction.client;

import java.util.UUID;

/** What account-service tells us about an account: who owns it and whether it is usable. */
public record AccountSummary(UUID id, UUID ownerId, String status) {
}
