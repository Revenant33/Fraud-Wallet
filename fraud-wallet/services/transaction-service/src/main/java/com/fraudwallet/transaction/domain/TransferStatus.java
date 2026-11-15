package com.fraudwallet.transaction.domain;

/**
 * Where a transfer is in its life.
 *
 * <pre>
 * PENDING --debit ok--> DEBITED --credit ok--> COMPLETED
 *    |                     |
 *    | debit refused       | credit refused for good
 *    v                     v
 *  FAILED <--refund ok-- REFUNDING
 * </pre>
 *
 * PENDING, DEBITED and REFUNDING are "in flight": money may be half moved, and the transfer
 * can be resumed by sending the same request again. COMPLETED and FAILED are final.
 */
public enum TransferStatus {
    PENDING,
    DEBITED,
    COMPLETED,
    REFUNDING,
    FAILED;

    public boolean isTerminal() {
        return this == COMPLETED || this == FAILED;
    }
}
