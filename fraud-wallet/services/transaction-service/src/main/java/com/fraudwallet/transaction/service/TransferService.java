package com.fraudwallet.transaction.service;

import java.math.BigDecimal;
import java.time.Clock;
import java.util.Optional;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;

import com.fraudwallet.transaction.client.AccountClient;
import com.fraudwallet.transaction.client.AccountRejectedException;
import com.fraudwallet.transaction.client.AccountServiceUnavailableException;
import com.fraudwallet.transaction.client.FraudChecker;
import com.fraudwallet.transaction.client.FraudVerdict;
import com.fraudwallet.transaction.domain.FraudCheck;
import com.fraudwallet.transaction.domain.IdempotencyKeyReusedException;
import com.fraudwallet.transaction.domain.Transfer;
import com.fraudwallet.transaction.domain.TransferNotFoundException;
import com.fraudwallet.transaction.domain.TransferNotHeldException;
import com.fraudwallet.transaction.domain.TransferRepository;
import com.fraudwallet.transaction.domain.TransferStatus;

/**
 * Runs a transfer: fast fraud check, debit the source, credit the destination, give the money
 * back if the credit is refused.
 *
 * Deliberately NOT @Transactional. Each step does a network call, and holding a database
 * transaction open while waiting for another service would tie up a connection for as long as
 * that service is slow. Instead, every state change is saved on its own (repository calls are
 * transactional by themselves), so the stored status always says how far we got.
 *
 * If a step cannot complete because account-service is unreachable, we stop, remember the
 * state, and leave the transfer in flight. Sending the same request again resumes it from
 * where it stopped. Because operation ids are derived from the transfer id, resuming never
 * moves money twice.
 *
 * The fraud check comes first and runs once per transfer: its result is stored, so a resumed
 * transfer is not checked again. If fraud-service cannot answer quickly, the transfer goes ahead
 * marked UNCHECKED (ADR 0005): a problem there must never stop money from moving.
 *
 * When a transfer completes, it is saved together with an outbox event for fraud-service (see
 * OutboxCompletionRecorder); a poller delivers the events later, so fraud-service being down never
 * affects a transfer.
 */
@Service
public class TransferService {

    private static final Logger log = LoggerFactory.getLogger(TransferService.class);

    private final TransferRepository transfers;
    private final AccountClient accounts;
    private final FraudChecker fraud;
    private final CompletionRecorder recorder;
    private final Clock clock;
    private static final int MAX_PAGE_SIZE = 100;

    /** Newest first. The page size is capped so nobody can ask for the whole table in one call. */
    public Page<Transfer> listForAccount(UUID accountId, int page, int size) {
        int safePage = Math.max(page, 0);
        int safeSize = Math.min(Math.max(size, 1), MAX_PAGE_SIZE);
        // "id" breaks ties, so two transfers created at the same instant never swap places between pages.
        Pageable pageable = PageRequest.of(safePage, safeSize,
                Sort.by(Sort.Direction.DESC, "createdAt").and(Sort.by(Sort.Direction.DESC, "id")));
        return transfers.findByFromAccountIdOrToAccountId(accountId, accountId, pageable);
    }

    @Autowired
    public TransferService(TransferRepository transfers, AccountClient accounts, Clock clock, FraudChecker fraud,
                           CompletionRecorder recorder) {
        this.transfers = transfers;
        this.accounts = accounts;
        this.clock = clock;
        this.fraud = fraud;
        this.recorder = recorder;
    }

    /** Without the outbox: a completed transfer is simply saved. Kept for tests that are not about events. */
    public TransferService(TransferRepository transfers, AccountClient accounts, Clock clock, FraudChecker fraud) {
        this(transfers, accounts, clock, fraud, transfers::save);
    }

    /** Without a fraud check or the outbox: every transfer is allowed. Kept for tests that are not about fraud. */
    public TransferService(TransferRepository transfers, AccountClient accounts, Clock clock) {
        this(transfers, accounts, clock, (from, to, amount) -> Optional.of(FraudVerdict.ALLOW));
    }

    /**
     * Creates the transfer, or resumes the one that already exists for this idempotency key,
     * then processes it as far as it can go.
     */
    public TransferOutcome create(String idempotencyKey, UUID fromAccountId, UUID toAccountId, BigDecimal amount) {
        Transfer existing = transfers.findByIdempotencyKey(idempotencyKey).orElse(null);
        if (existing != null) {
            return resume(existing, fromAccountId, toAccountId, amount);
        }

        Transfer created = Transfer.create(UUID.randomUUID(), idempotencyKey, fromAccountId, toAccountId,
                amount, clock.instant());
        try {
            created = transfers.saveAndFlush(created);
        } catch (DataIntegrityViolationException race) {
            // Another request with the same key was saved between our lookup and our insert.
            Transfer winner = transfers.findByIdempotencyKey(idempotencyKey).orElseThrow(() -> race);
            return resume(winner, fromAccountId, toAccountId, amount);
        }
        return new TransferOutcome(process(created), true);
    }

    public Transfer get(UUID id) {
        return transfers.findById(id).orElseThrow(TransferNotFoundException::new);
    }

    private TransferOutcome resume(Transfer existing, UUID fromAccountId, UUID toAccountId, BigDecimal amount) {
        if (!existing.isSameRequest(fromAccountId, toAccountId, amount)) {
            throw new IdempotencyKeyReusedException();
        }
        return new TransferOutcome(process(existing), false);
    }

    /**
     * An analyst approved a held transfer: it continues with the debit, exactly like a transfer
     * the check allowed. Asking again is harmless: a transfer already released is simply resumed.
     */
    public Transfer release(UUID id) {
        Transfer transfer = get(id);
        if (transfer.getStatus() == TransferStatus.UNDER_REVIEW) {
            transfer.release(clock.instant());
            return process(transfers.save(transfer));
        }
        if (transfer.getFraudCheck() == FraudCheck.RELEASED) {
            return process(transfer);
        }
        throw new TransferNotHeldException(transfer.getStatus());
    }

    /** An analyst refused a held transfer: it fails and no money moves. Asking again is harmless. */
    public Transfer rejectHeld(UUID id) {
        Transfer transfer = get(id);
        if (transfer.getStatus() == TransferStatus.UNDER_REVIEW) {
            transfer.rejectByAnalyst(clock.instant());
            return transfers.save(transfer);
        }
        if (transfer.getStatus() == TransferStatus.FAILED
                && Transfer.REJECTED_BY_ANALYST.equals(transfer.getFailureCode())) {
            return transfer;
        }
        throw new TransferNotHeldException(transfer.getStatus());
    }

    /** Used by the recovery job: moves a stuck transfer forward. */
    public Transfer resumeStuck(Transfer transfer) {
        return process(transfer);
    }

    /**
     * Moves the transfer forward as far as possible. Each step saves its own result.
     * A transfer UNDER_REVIEW matches none of the steps: it waits for an analyst.
     */
    private Transfer process(Transfer transfer) {
        Transfer current = transfer;
        try {
            if (current.getStatus() == TransferStatus.PENDING && current.getFraudCheck() == null) {
                current = fraudStep(current);
            }
            if (current.getStatus() == TransferStatus.PENDING) {
                current = debitStep(current);
            }
            if (current.getStatus() == TransferStatus.DEBITED) {
                current = creditStep(current);
            }
            if (current.getStatus() == TransferStatus.REFUNDING) {
                current = refundStep(current);
            }
            return current;
        } catch (AccountServiceUnavailableException unknownOutcome) {
            // We could not find out what happened. Keep the state, note the problem, stop here.
            log.warn("Transfer {} stays {}: {}", current.getId(), current.getStatus(), unknownOutcome.getMessage());
            current.recordAttemptFailure(unknownOutcome.getMessage(), clock.instant());
            return transfers.save(current);
        }
    }

    /** The fast fraud check. It either lets the transfer go on, holds it, or refuses it. No money has moved yet. */
    private Transfer fraudStep(Transfer transfer) {
        Optional<FraudVerdict> verdict = fraud.check(transfer.getId(), transfer.getFromAccountId(),
                transfer.getToAccountId(), transfer.getAmount());
        if (verdict.isEmpty()) {
            log.warn("Transfer {} goes ahead UNCHECKED: the fraud check could not answer", transfer.getId());
            transfer.recordFraudCheck(FraudCheck.UNCHECKED, clock.instant());
        } else {
            switch (verdict.get()) {
                case ALLOW -> transfer.recordFraudCheck(FraudCheck.ALLOW, clock.instant());
                case HOLD -> {
                    log.info("Transfer {} held for review", transfer.getId());
                    transfer.markUnderReview(clock.instant());
                }
                case BLOCK -> {
                    log.info("Transfer {} blocked by the fraud check", transfer.getId());
                    transfer.markBlockedByFraud(clock.instant());
                }
            }
        }
        return transfers.save(transfer);
    }

    private Transfer debitStep(Transfer transfer) {
        try {
            accounts.debit(transfer.getFromAccountId(), OperationIds.debit(transfer.getId()), transfer.getAmount());
        } catch (AccountRejectedException rejected) {
            transfer.markFailed(rejected.getCode(), clock.instant());
            return transfers.save(transfer);
        }
        transfer.markDebited(clock.instant());
        return transfers.save(transfer);
    }

    private Transfer creditStep(Transfer transfer) {
        try {
            accounts.credit(transfer.getToAccountId(), OperationIds.credit(transfer.getId()), transfer.getAmount());
        } catch (AccountRejectedException rejected) {
            // The money has left the source and cannot arrive: it must be given back.
            transfer.markRefunding(rejected.getCode(), clock.instant());
            return transfers.save(transfer);
        }
        transfer.markCompleted(clock.instant());
        // Saved together with its outbox event, in one database transaction.
        return recorder.saveCompleted(transfer);
    }

    private Transfer refundStep(Transfer transfer) {
        try {
            accounts.credit(transfer.getFromAccountId(), OperationIds.refund(transfer.getId()), transfer.getAmount());
        } catch (AccountRejectedException rejected) {
            // Should be impossible (refunds work even on frozen accounts), except for a closed
            // account. Needs a human: we keep the transfer REFUNDING so it stays visible.
            log.error("Refund of transfer {} refused: {}. Manual intervention needed.",
                    transfer.getId(), rejected.getCode());
            transfer.recordAttemptFailure("REFUND_REJECTED: " + rejected.getCode(), clock.instant());
            return transfers.save(transfer);
        }
        transfer.markRefunded(clock.instant());
        return transfers.save(transfer);
    }
}
