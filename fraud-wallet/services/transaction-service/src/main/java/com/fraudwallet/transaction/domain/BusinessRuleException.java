package com.fraudwallet.transaction.domain;

/**
 * A request that is well formed but breaks a business rule. The web layer maps it to
 * 409 Conflict with the machine-readable {@code code}. The message is PUBLIC.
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
