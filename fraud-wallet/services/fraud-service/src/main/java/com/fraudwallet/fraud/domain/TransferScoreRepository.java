package com.fraudwallet.fraud.domain;

import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

public interface TransferScoreRepository extends JpaRepository<TransferScore, UUID> {
}
