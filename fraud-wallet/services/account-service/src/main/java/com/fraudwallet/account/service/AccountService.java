package com.fraudwallet.account.service;

import java.math.BigDecimal;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.fraudwallet.account.domain.Account;
import com.fraudwallet.account.domain.AccountNotFoundException;
import com.fraudwallet.account.domain.AccountRepository;

/**
 * Business logic for accounts. It knows nothing about HTTP: the web layer calls it,
 * and later the Kafka consumers and other services will too.
 */
@Service
public class AccountService {

    /** The project handles a single currency (see the project brief, scope section). */
    public static final String CURRENCY = "EUR";

    /** Account numbers have 12 random digits: 0 to 999 999 999 999. */
    private static final long ACCOUNT_NUMBER_BOUND = 1_000_000_000_000L;

    private final AccountRepository accountRepository;
    private final Clock clock;

    /** Cryptographically strong, so account numbers cannot be guessed or enumerated. */
    private final SecureRandom random = new SecureRandom();

    public AccountService(AccountRepository accountRepository, Clock clock) {
        this.accountRepository = accountRepository;
        this.clock = clock;
    }

    /**
     * Opens an account. A null deposit means an empty account.
     */
    @Transactional
    public Account create(UUID ownerId, BigDecimal initialDeposit) {
        BigDecimal openingBalance = initialDeposit == null ? BigDecimal.ZERO : initialDeposit;
        // PostgreSQL keeps microseconds, so cut here and the response matches what is stored.
        Instant now = Instant.now(clock).truncatedTo(ChronoUnit.MICROS);

        Account account = Account.open(ownerId, nextAccountNumber(), CURRENCY, openingBalance, now);
        return accountRepository.save(account);
    }

    @Transactional(readOnly = true)
    public Account get(UUID id) {
        return accountRepository.findById(id).orElseThrow(() -> new AccountNotFoundException(id));
    }

    /**
     * The account, but only if it belongs to the given owner. Someone else's account gets the
     * same answer as one that does not exist, so nobody can probe which ids are in use.
     */
    @Transactional(readOnly = true)
    public Account getForOwner(UUID id, UUID ownerId) {
        Account account = accountRepository.findById(id).orElseThrow(() -> new AccountNotFoundException(id));
        if (!account.getOwnerId().equals(ownerId)) {
            throw new AccountNotFoundException(id);
        }
        return account;
    }

    @Transactional(readOnly = true)
    public List<Account> listByOwner(UUID ownerId) {
        return accountRepository.findAllByOwnerIdOrderByCreatedAtAsc(ownerId);
    }

    /**
     * Blocks outgoing payments from the account. Used by fraud-service. Safe to repeat: freezing a
     * frozen account changes nothing. The row is locked first, so a debit running at the same moment
     * either finishes before the freeze or is refused after it, never half and half.
     */
    @Transactional
    public Account freeze(UUID id) {
        Account account = accountRepository.findByIdForUpdate(id).orElseThrow(() -> new AccountNotFoundException(id));
        account.freeze();
        return account;
    }

    /** Lifts a freeze. Safe to repeat. */
    @Transactional
    public Account unfreeze(UUID id) {
        Account account = accountRepository.findByIdForUpdate(id).orElseThrow(() -> new AccountNotFoundException(id));
        account.unfreeze();
        return account;
    }

    private String nextAccountNumber() {
        String candidate;
        do {
            candidate = String.format("FW%012d", random.nextLong(ACCOUNT_NUMBER_BOUND));
            // The UNIQUE constraint in the database is the final safety net.
        } while (accountRepository.existsByAccountNumber(candidate));
        return candidate;
    }
}
