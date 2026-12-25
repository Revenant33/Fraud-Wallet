package com.fraudwallet.fraud.domain;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import java.math.BigDecimal;

import org.springframework.data.domain.Pageable;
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

    // ---- what the model's features are computed from (docs/ml/CONTRACT.md) ------------------

    /** Completed transfers that have no score yet, oldest first. */
    @Query("select h from TransferHistory h where not exists "
            + "(select 1 from TransferScore s where s.transferId = h.transferId) "
            + "order by h.occurredAt asc, h.transferId asc")
    List<TransferHistory> findUnscored(Pageable pageable);

    /** Amounts of the sender's earlier transfers, newest first (the caller limits how many). */
    @Query("select h.amount from TransferHistory h where h.fromAccountId = :from and h.occurredAt < :before "
            + "order by h.occurredAt desc, h.transferId desc")
    List<BigDecimal> findEarlierAmounts(@Param("from") UUID from, @Param("before") Instant before, Pageable pageable);

    /** Transfers by this sender in [start, end). */
    long countByFromAccountIdAndOccurredAtGreaterThanEqualAndOccurredAtLessThan(UUID from, Instant start, Instant end);

    /** Total sent by this sender in [start, end). */
    @Query("select coalesce(sum(h.amount), 0) from TransferHistory h where h.fromAccountId = :from "
            + "and h.occurredAt >= :start and h.occurredAt < :end")
    BigDecimal sumSent(@Param("from") UUID from, @Param("start") Instant start, @Param("end") Instant end);

    boolean existsByFromAccountIdAndToAccountIdAndOccurredAtLessThan(UUID from, UUID to, Instant before);

    boolean existsByFromAccountIdAndOccurredAtLessThan(UUID from, Instant before);

    /** How many different accounts sent money to this recipient in [start, end). */
    @Query("select count(distinct h.fromAccountId) from TransferHistory h where h.toAccountId = :to "
            + "and h.occurredAt >= :start and h.occurredAt < :end")
    long countDistinctSenders(@Param("to") UUID to, @Param("start") Instant start, @Param("end") Instant end);
}
