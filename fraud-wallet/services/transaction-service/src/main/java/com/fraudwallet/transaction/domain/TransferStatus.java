package com.fraudwallet.transaction.domain;

/**
 * Where a transfer is in its life.
 *
 * <pre>
 *            fraud check
 * PENDING ----HOLD----> UNDER_REVIEW   (an analyst decides; no money has moved)
 *    |
 *    +----BLOCK----> FAILED (FRAUD_BLOCKED, no money has moved)
 *    |
 *    +--ALLOW (or check unavailable)--> debit --> DEBITED --credit ok--> COMPLETED
 *                                          |                 |
 *                                          | debit refused   | credit refused for good
 *                                          v                 v
 *                                        FAILED <--refund ok-- REFUNDING
 * </pre>
 *
 * PENDING, DEBITED and REFUNDING are "in flight": money may be half moved, and the transfer
 * can be resumed by sending the same request again (or by the recovery job). UNDER_REVIEW is
 * waiting for a human, so the recovery job leaves it alone. COMPLETED and FAILED are final.
 */
public enum TransferStatus {
    PENDING,
    DEBITED,
    COMPLETED,
    REFUNDING,
    FAILED,
    UNDER_REVIEW;

    public boolean isTerminal() {
        return this == COMPLETED || this == FAILED;
    }
}
