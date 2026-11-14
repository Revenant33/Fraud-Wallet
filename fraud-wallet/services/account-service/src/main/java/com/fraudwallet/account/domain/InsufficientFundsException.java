package com.fraudwallet.account.domain;

public class InsufficientFundsException extends BusinessRuleException {

    public InsufficientFundsException() {
        super("INSUFFICIENT_FUNDS", "The account does not have enough funds.");
    }
}
