package com.fraudwallet.fraud.domain;

import java.time.Instant;
import java.util.UUID;

import java.math.BigDecimal;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

public interface TransferHistoryRepository extends JpaRepository<TransferHistory, UUID> {

    /** How many transfers this account sent since the given moment (inclusive). */
    long countByFromAccountIdAndOccurredAtGreaterThanEqual(UUID fromAccountId, Instant since);

    /** Has this account ever sent money to that recipient? */
    boolean existsByFromAccountIdAndToAccountId(UUID fromAccountId, UUID toAccountId);

    /**
     * Stores a completed transfer unless we already have it. Returns 1 if it was stored, 0 if it was
     * already there. The database decides, so two copies of the same event arriving at the same
     * moment cannot both be stored, and an event received twice never changes what is stored.
     */
    @Modifying
    @Transactional
    @Query(value = "INSERT INTO transfer_history (transfer_id, from_account_id, to_account_id, amount, occurred_at) "
            + "VALUES (:id, :from, :to, :amount, :at) ON CONFLICT (transfer_id) DO NOTHING", nativeQuery = true)
    int insertIfAbsent(@Param("id") UUID id, @Param("from") UUID from, @Param("to") UUID to,
                       @Param("amount") BigDecimal amount, @Param("at") Instant at);
}
