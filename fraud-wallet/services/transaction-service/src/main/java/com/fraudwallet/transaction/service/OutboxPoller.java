package com.fraudwallet.transaction.service;

import java.time.Clock;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.fraudwallet.transaction.client.EventDeliveryException;
import com.fraudwallet.transaction.client.FraudEventsClient;
import com.fraudwallet.transaction.domain.OutboxEvent;
import com.fraudwallet.transaction.domain.OutboxEventRepository;

/**
 * Delivers the outbox events to fraud-service, oldest first, every few seconds.
 *
 * - Delivered: the event is marked with the delivery time.
 * - fraud-service unreachable: we note the failure and STOP for this round (no point hammering a
 *   service that is down, and order is kept). The next round tries again from the same event.
 * - fraud-service refused the event for good (a 4xx): we note it and go on with the next one, so
 *   one bad event cannot block all the others. It stays in the table, visible, for a human.
 *
 * Delivery is at least once: a crash between "delivered" and "marked delivered" sends the event
 * twice, which is fine because fraud-service ignores an event it already has.
 * Designed for a single instance of transaction-service.
 */
@Component
public class OutboxPoller {

    private static final Logger log = LoggerFactory.getLogger(OutboxPoller.class);

    private final OutboxEventRepository outbox;
    private final FraudEventsClient events;
    private final Clock clock;
    private final int batchSize;
    private final boolean enabled;

    public OutboxPoller(OutboxEventRepository outbox, FraudEventsClient events, Clock clock,
                        @Value("${outbox.batch-size:50}") int batchSize,
                        @Value("${outbox.enabled:true}") boolean enabled) {
        this.outbox = outbox;
        this.events = events;
        this.clock = clock;
        this.batchSize = batchSize;
        this.enabled = enabled;
    }

    @Scheduled(fixedDelayString = "${outbox.poll-interval-ms:5000}", initialDelayString = "${outbox.poll-interval-ms:5000}")
    public void run() {
        if (!enabled) {
            return;
        }
        try {
            deliverPending();
        } catch (RuntimeException e) {
            log.warn("Outbox round failed: {}", e.getMessage());
        }
    }

    /** One round. Returns how many events were delivered. Public so tests can run a round on demand. */
    public int deliverPending() {
        List<OutboxEvent> batch = outbox.findByDeliveredAtIsNullOrderByCreatedAtAscIdAsc(PageRequest.of(0, batchSize));
        int delivered = 0;
        for (OutboxEvent event : batch) {
            try {
                events.sendTransferCompleted(event.getPayload());
                event.markDelivered(clock.instant());
                outbox.save(event);
                delivered++;
            } catch (EventDeliveryException failure) {
                event.recordFailure(failure.getMessage(), clock.instant());
                outbox.save(event);
                if (failure.isRejected()) {
                    log.error("Event {} for transfer {} was refused by fraud-service: {}",
                            event.getId(), event.getTransferId(), failure.getMessage());
                    continue; // do not let one refused event block the rest
                }
                log.warn("fraud-service unreachable, will retry: {}", failure.getMessage());
                break;
            }
        }
        return delivered;
    }
}
