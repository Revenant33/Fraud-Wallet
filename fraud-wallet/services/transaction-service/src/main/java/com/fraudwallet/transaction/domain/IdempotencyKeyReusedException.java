package com.fraudwallet.transaction.domain;

public class IdempotencyKeyReusedException extends BusinessRuleException {

    public IdempotencyKeyReusedException() {
        super("IDEMPOTENCY_KEY_REUSED", "This Idempotency-Key was already used for a different transfer.");
    }
}
