package com.fraudwallet.account.domain;

import java.util.UUID;

public class AccountNotFoundException extends RuntimeException {

    public AccountNotFoundException(UUID id) {
        // This message goes to the logs only; the HTTP response stays generic.
        super("Account " + id + " not found");
    }
}
