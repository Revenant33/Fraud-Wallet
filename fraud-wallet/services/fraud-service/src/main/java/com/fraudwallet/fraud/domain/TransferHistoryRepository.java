package com.fraudwallet.fraud.domain;

import java.time.Instant;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

public interface TransferHistoryRepository extends JpaRepository<TransferHistory, UUID> {

    /** How many transfers this account sent since the given moment (inclusive). */
    long countByFromAccountIdAndOccurredAtGreaterThanEqual(UUID fromAccountId, Instant since);

    /** Has this account ever sent money to that recipient? */
    boolean existsByFromAccountIdAndToAccountId(UUID fromAccountId, UUID toAccountId);
}
