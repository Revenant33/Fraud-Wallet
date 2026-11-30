package com.fraudwallet.transaction.domain;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

public interface TransferRepository extends JpaRepository<Transfer, UUID> {

    Optional<Transfer> findByIdempotencyKey(String idempotencyKey);
    List<Transfer> findByStatusInAndUpdatedAtBefore(Collection<TransferStatus> statuses, Instant cutoff);
}
