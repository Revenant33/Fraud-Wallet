package com.fraudwallet.transaction.client;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.UUID;

/** Asks "may this transfer go ahead?". An empty answer means "could not find out". */
public interface FraudChecker {

    Optional<FraudVerdict> check(UUID fromAccountId, UUID toAccountId, BigDecimal amount);

    /**
     * Same question, also telling fraud-service which transfer this is, so that if it holds the
     * transfer it can open a case for an analyst that points to it. By default the id is ignored.
     */
    default Optional<FraudVerdict> check(UUID transferId, UUID fromAccountId, UUID toAccountId, BigDecimal amount) {
        return check(fromAccountId, toAccountId, amount);
    }
}
