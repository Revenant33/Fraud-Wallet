package com.fraudwallet.fraud.domain;

import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

public interface FraudCaseRepository extends JpaRepository<FraudCase, UUID> {

    boolean existsByTransferId(UUID transferId);
}
