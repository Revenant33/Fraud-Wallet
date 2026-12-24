package com.fraudwallet.transaction.service;

import java.time.Clock;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.fraudwallet.transaction.domain.OutboxEvent;
import com.fraudwallet.transaction.domain.Transfer;
import com.fraudwallet.transaction.domain.TransferRepository;
import com.fraudwallet.transaction.domain.OutboxEventRepository;

/**
 * Saves a completed transfer AND its outbox event in one database transaction. This is the whole
 * point of the outbox: a transfer can never be completed without its event being recorded, and
 * an event can never exist for a transfer that did not complete. (TransferService itself is not
 * transactional, because of its network calls; only this short database write is.)
 */
@Component
public class OutboxCompletionRecorder implements CompletionRecorder {

    private final TransferRepository transfers;
    private final OutboxEventRepository outbox;
    private final Clock clock;

    public OutboxCompletionRecorder(TransferRepository transfers, OutboxEventRepository outbox, Clock clock) {
        this.transfers = transfers;
        this.outbox = outbox;
        this.clock = clock;
    }

    @Override
    @Transactional
    public Transfer saveCompleted(Transfer completed) {
        Transfer saved = transfers.save(completed);
        outbox.save(OutboxEvent.transferCompleted(saved.getId(), TransferCompletedEvent.toJson(saved), clock.instant()));
        return saved;
    }
}
