package com.fraudwallet.account.domain;

import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Spring Data generates the implementation from the method names.
 */
public interface AccountRepository extends JpaRepository<Account, UUID> {

    boolean existsByAccountNumber(String accountNumber);

    List<Account> findAllByOwnerIdOrderByCreatedAtAsc(UUID ownerId);
}
