package com.fraudwallet.transaction.client;

/** The answer of the fast fraud check. */
public enum FraudVerdict {
    ALLOW,
    HOLD,
    BLOCK
}
