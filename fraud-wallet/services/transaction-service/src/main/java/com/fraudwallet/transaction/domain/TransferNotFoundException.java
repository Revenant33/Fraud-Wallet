package com.fraudwallet.transaction.domain;

public class TransferNotFoundException extends RuntimeException {

    public TransferNotFoundException() {
        super("Transfer not found");
    }
}
