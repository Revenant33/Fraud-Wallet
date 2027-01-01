package com.fraudwallet.fraud.domain;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

public interface FraudCaseRepository extends JpaRepository<FraudCase, UUID>, JpaSpecificationExecutor<FraudCase> {

    boolean existsByTransferId(UUID transferId);

    /** Cases in one status, oldest first (the analyst works through the queue in order). */
    List<FraudCase> findByStatusOrderByCreatedAtAsc(CaseStatus status, Pageable pageable);

    /** Cases created in [from, to): the base of the analytics. */
    List<FraudCase> findByCreatedAtGreaterThanEqualAndCreatedAtLessThan(Instant from, Instant to);

    /**
     * Records the analyst's decision, but only if the case is still OPEN. The database decides, so two
     * analysts deciding at the same moment cannot both win: the second gets 0 and is told it is too late.
     */
    @Modifying
    @Transactional
    @Query("update FraudCase c set c.status = :status, c.decidedAt = :at, c.decidedBy = :by "
            + "where c.id = :id and c.status = com.fraudwallet.fraud.domain.CaseStatus.OPEN")
    int decideIfOpen(@Param("id") UUID id, @Param("status") CaseStatus status,
                     @Param("at") Instant at, @Param("by") UUID by);
}
