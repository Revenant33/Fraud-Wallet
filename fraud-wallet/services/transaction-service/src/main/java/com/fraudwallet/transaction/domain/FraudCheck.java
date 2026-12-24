package com.fraudwallet.transaction.domain;

/** What the fast fraud check said about a transfer, kept for the audit trail. Null = not checked yet. */
public enum FraudCheck {
    /** fraud-service said the transfer looked fine. */
    ALLOW,
    /** fraud-service asked for a review: the transfer waits in UNDER_REVIEW. */
    HOLD,
    /** fraud-service refused the transfer. */
    BLOCK,
    /** fraud-service did not answer in time (or is switched off): the transfer went ahead unchecked. */
    UNCHECKED,
    /** An analyst approved a held transfer. */
    RELEASED
}
