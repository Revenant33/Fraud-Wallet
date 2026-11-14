package com.fraudwallet.account.domain;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import jakarta.persistence.LockModeType;

/**
 * Spring Data generates the implementation from the method names.
 */
public interface AccountRepository extends JpaRepository<Account, UUID> {

    boolean existsByAccountNumber(String accountNumber);

    List<Account> findAllByOwnerIdOrderByCreatedAtAsc(UUID ownerId);

    /**
     * Loads the account and locks its row (SELECT ... FOR UPDATE) until the transaction ends.
     * Anyone else who wants to change the same account waits here, so changes to one account
     * happen one after another and the balance can never be read, then overwritten, by two
     * requests at the same time. Must be called inside a transaction.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from Account a where a.id = :id")
    Optional<Account> findByIdForUpdate(@Param("id") UUID id);
}
