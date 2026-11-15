package com.fraudwallet.transaction.domain;

/** The transfer itself makes no sense (same account twice, amount not positive, ...). Maps to 400. */
public class InvalidTransferException extends RuntimeException {

    public InvalidTransferException(String message) {
        super(message);
    }
}
