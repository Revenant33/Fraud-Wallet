package com.fraudwallet.transaction.client;

/**
 * account-service answered, and the answer is a definitive "no" (not enough money, account
 * not active, unknown account). Nothing moved, and asking again will not change the answer,
 * so this is never retried and never counts against the circuit breaker.
 */
public class AccountRejectedException extends RuntimeException {

    private final String code;

    public AccountRejectedException(String code) {
        super("account-service rejected the operation: " + code);
        this.code = code;
    }

    public String getCode() {
        return code;
    }
}
