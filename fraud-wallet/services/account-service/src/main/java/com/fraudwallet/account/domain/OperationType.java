package com.fraudwallet.account.domain;

public enum OperationType {
    /** Money leaves the account. */
    DEBIT,
    /** Money enters the account (also used for refunds). */
    CREDIT
}
