package com.fraudwallet.account.service;

import com.fraudwallet.account.domain.AccountOperation;

/**
 * Result of a debit or credit.
 *
 * @param operation the recorded operation
 * @param replayed  true if this exact request had already been applied earlier and we only
 *                  returned the original result, without moving any money
 */
public record OperationOutcome(AccountOperation operation, boolean replayed) {
}
