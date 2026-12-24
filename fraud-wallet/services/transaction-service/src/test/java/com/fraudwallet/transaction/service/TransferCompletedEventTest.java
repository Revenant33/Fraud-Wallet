package com.fraudwallet.transaction.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.fraudwallet.transaction.domain.Transfer;

class TransferCompletedEventTest {

    @Test
    void theJsonCarriesTheTransferAndTheCompletionTime() {
        UUID id = UUID.randomUUID();
        UUID from = UUID.randomUUID();
        UUID to = UUID.randomUUID();
        Transfer transfer = Transfer.create(id, "key", from, to, new BigDecimal("12.5"), Instant.parse("2026-12-24T10:00:00Z"));
        transfer.markDebited(Instant.parse("2026-12-24T10:00:01Z"));
        transfer.markCompleted(Instant.parse("2026-12-24T10:00:02Z"));

        assertThat(TransferCompletedEvent.toJson(transfer)).isEqualTo(
                "{\"schemaVersion\":1,\"transferId\":\"" + id + "\",\"fromAccountId\":\"" + from
                        + "\",\"toAccountId\":\"" + to + "\",\"amount\":12.50,\"occurredAt\":\"2026-12-24T10:00:02Z\"}");
    }
}
