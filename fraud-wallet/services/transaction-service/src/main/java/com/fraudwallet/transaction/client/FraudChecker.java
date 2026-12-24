package com.fraudwallet.transaction.client;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.UUID;

/** Asks "may this transfer go ahead?". An empty answer means "could not find out". */
public interface FraudChecker {

    Optional<FraudVerdict> check(UUID fromAccountId, UUID toAccountId, BigDecimal amount);
}
