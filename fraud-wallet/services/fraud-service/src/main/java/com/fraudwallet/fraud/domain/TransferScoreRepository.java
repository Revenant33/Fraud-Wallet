package com.fraudwallet.fraud.domain;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface TransferScoreRepository extends JpaRepository<TransferScore, UUID> {

    /** Only the scores (not the features or reasons) of transfers scored in [from, to). */
    @Query("select s.score from TransferScore s where s.scoredAt >= :from and s.scoredAt < :to")
    List<BigDecimal> scoresBetween(@Param("from") Instant from, @Param("to") Instant to);
}
