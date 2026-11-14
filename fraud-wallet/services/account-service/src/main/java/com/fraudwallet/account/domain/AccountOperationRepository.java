package com.fraudwallet.account.domain;

import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

public interface AccountOperationRepository extends JpaRepository<AccountOperation, UUID> {
}
