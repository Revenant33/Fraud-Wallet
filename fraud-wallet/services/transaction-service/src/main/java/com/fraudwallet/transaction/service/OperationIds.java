package com.fraudwallet.transaction.service;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

/**
 * The operation ids we send to account-service are derived from the transfer id, not random.
 * Sending the same transfer's debit twice therefore always uses the same id, so
 * account-service recognises the repeat and moves nothing. No extra storage is needed: the id
 * can be recomputed at any time, even after a crash.
 */
final class OperationIds {

    private OperationIds() {
    }

    static UUID debit(UUID transferId) {
        return derive(transferId, "debit");
    }

    static UUID credit(UUID transferId) {
        return derive(transferId, "credit");
    }

    static UUID refund(UUID transferId) {
        return derive(transferId, "refund");
    }

    private static UUID derive(UUID transferId, String step) {
        return UUID.nameUUIDFromBytes(("transfer:" + transferId + ":" + step).getBytes(StandardCharsets.UTF_8));
    }
}
