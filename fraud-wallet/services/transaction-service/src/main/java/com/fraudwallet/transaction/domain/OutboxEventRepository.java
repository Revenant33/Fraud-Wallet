package com.fraudwallet.transaction.domain;

import java.util.List;
import java.util.UUID;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface OutboxEventRepository extends JpaRepository<OutboxEvent, UUID> {

    /** Events not delivered yet, oldest first (so fraud-service sees transfers in order). */
    List<OutboxEvent> findByDeliveredAtIsNullOrderByCreatedAtAscIdAsc(Pageable pageable);

    List<OutboxEvent> findByTransferId(UUID transferId);
}
