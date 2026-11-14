package com.fraudwallet.account.domain;

/**
 * A request that is well formed but breaks a business rule (not enough money, account
 * blocked, ...). The web layer maps it to 409 Conflict and exposes the machine-readable
 * {@code code}, so another service can react to it without parsing text.
 *
 * The message is PUBLIC, it is sent to the caller: never put balances or identifiers in it.
 */
public abstract class BusinessRuleException extends RuntimeException {

    private final String code;

    protected BusinessRuleException(String code, String message) {
        super(message);
        this.code = code;
    }

    public String getCode() {
        return code;
    }
}
