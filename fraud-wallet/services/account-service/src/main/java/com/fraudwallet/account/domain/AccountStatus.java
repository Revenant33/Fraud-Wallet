package com.fraudwallet.account.domain;

public enum AccountStatus {
    /** Normal account. */
    ACTIVE,
    /** Blocked by the fraud system or an analyst; no money may move. */
    FROZEN,
    /** Closed by the customer. */
    CLOSED
}
