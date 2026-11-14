package com.fraudwallet.account.domain;

public class AccountNotActiveException extends BusinessRuleException {

    public AccountNotActiveException() {
        super("ACCOUNT_NOT_ACTIVE", "The account's status does not allow this operation.");
    }
}
