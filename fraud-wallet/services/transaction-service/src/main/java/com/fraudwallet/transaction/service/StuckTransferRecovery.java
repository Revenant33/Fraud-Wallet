package com.fraudwallet.transaction.service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.fraudwallet.transaction.domain.Transfer;
import com.fraudwallet.transaction.domain.TransferRepository;
import com.fraudwallet.transaction.domain.TransferStatus;

/** Finishes transfers that got stuck because nobody retried them. */
@Component
public class StuckTransferRecovery {

    private static final Logger log = LoggerFactory.getLogger(StuckTransferRecovery.class);

    private final TransferRepository transfers;
    private final TransferService service;
    private final Clock clock;
    private final Duration minAge;

    public StuckTransferRecovery(TransferRepository transfers, TransferService service, Clock clock,
                                 @Value("${transfer.recovery.min-age-seconds:30}") long minAgeSeconds) {
        this.transfers = transfers;
        this.service = service;
        this.clock = clock;
        this.minAge = Duration.ofSeconds(minAgeSeconds);
    }

    @Scheduled(fixedDelayString = "${transfer.recovery.interval-ms:15000}")
    public void recover() {
        Instant cutoff = clock.instant().minus(minAge);
        List<Transfer> stuck = transfers.findByStatusInAndUpdatedAtBefore(
                List.of(TransferStatus.PENDING, TransferStatus.DEBITED, TransferStatus.REFUNDING), cutoff);

        for (Transfer transfer : stuck) {
            try {
                service.resumeStuck(transfer);
            } catch (Exception e) {
                // Includes optimistic-lock conflicts: another writer already moved it on.
                log.warn("Recovery of transfer {} skipped: {}", transfer.getId(), e.getMessage());
            }
        }
    }
}