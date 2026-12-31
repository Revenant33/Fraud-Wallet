package com.fraudwallet.transaction.domain;

/** An analyst's decision reached a transfer that is not waiting for review (any more). Answered with 409. */
public class TransferNotHeldException extends BusinessRuleException {

    public TransferNotHeldException(TransferStatus status) {
        super("TRANSFER_NOT_HELD", "The transfer is not waiting for review (status " + status + ").");
    }
}
