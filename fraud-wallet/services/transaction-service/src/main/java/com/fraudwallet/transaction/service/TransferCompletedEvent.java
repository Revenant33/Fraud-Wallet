package com.fraudwallet.transaction.service;

import com.fraudwallet.transaction.domain.Transfer;

/**
 * The message fraud-service receives when a transfer completes (docs/events/transfer-completed.md).
 * Built by hand because every value is an id, a number or a timestamp: nothing needs escaping.
 */
public final class TransferCompletedEvent {

    public static final int SCHEMA_VERSION = 1;

    private TransferCompletedEvent() {
    }

    public static String toJson(Transfer transfer) {
        return "{\"schemaVersion\":" + SCHEMA_VERSION
                + ",\"transferId\":\"" + transfer.getId() + "\""
                + ",\"fromAccountId\":\"" + transfer.getFromAccountId() + "\""
                + ",\"toAccountId\":\"" + transfer.getToAccountId() + "\""
                + ",\"amount\":" + transfer.getAmount().toPlainString()
                + ",\"occurredAt\":\"" + transfer.getUpdatedAt() + "\"}";
    }
}
