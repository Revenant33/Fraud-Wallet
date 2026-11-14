package com.fraudwallet.account.service;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.fraudwallet.account.domain.Account;
import com.fraudwallet.account.domain.AccountNotFoundException;
import com.fraudwallet.account.domain.AccountOperation;
import com.fraudwallet.account.domain.AccountOperationRepository;
import com.fraudwallet.account.domain.AccountRepository;
import com.fraudwallet.account.domain.OperationIdReusedException;
import com.fraudwallet.account.domain.OperationType;

/**
 * Moves money in and out of accounts, safely.
 *
 * Two problems are solved here, and both only appear once other services call us over a network:
 *
 * 1. Retries. A call can time out even though we did the work. The caller then does not know
 *    whether the money moved, so it must be allowed to send the same request again. Every
 *    request therefore carries an operationId; if we have already applied it, we return the
 *    original result and move nothing.
 *
 * 2. Concurrency. Two requests can hit the same account at the same moment. We lock the
 *    account row first, so they run one after the other and the checks (replay, enough funds)
 *    always see the latest state.
 */
@Service
public class AccountOperationService {

    private final AccountRepository accountRepository;
    private final AccountOperationRepository operationRepository;
    private final Clock clock;

    public AccountOperationService(AccountRepository accountRepository,
                                   AccountOperationRepository operationRepository,
                                   Clock clock) {
        this.accountRepository = accountRepository;
        this.operationRepository = operationRepository;
        this.clock = clock;
    }

    /**
     * Applies a debit or a credit exactly once, however many times the request is sent.
     * Only successful operations are remembered: a rejected one (for example not enough
     * funds) changes nothing and can be retried later.
     */
    @Transactional
    public OperationOutcome apply(UUID accountId, UUID operationId, OperationType type, BigDecimal amount) {
        // Order matters. Lock first, then look for a previous result: a concurrent twin of this
        // request waits at the lock, and once it gets in, it finds the first one's result.
        Account account = accountRepository.findByIdForUpdate(accountId)
                .orElseThrow(() -> new AccountNotFoundException(accountId));

        Optional<AccountOperation> previous = operationRepository.findById(operationId);
        if (previous.isPresent()) {
            AccountOperation operation = previous.get();
            if (!operation.isSameRequest(accountId, type, amount)) {
                // Same id, different request: a bug in the caller. Refuse instead of guessing.
                throw new OperationIdReusedException();
            }
            return new OperationOutcome(operation, true);
        }

        if (type == OperationType.DEBIT) {
            account.debit(amount);
        } else {
            account.credit(amount);
        }

        Instant now = Instant.now(clock).truncatedTo(ChronoUnit.MICROS);
        AccountOperation operation = operationRepository.save(
                AccountOperation.record(operationId, accountId, type, amount, account.getBalance(), now));
        return new OperationOutcome(operation, false);
    }
}
