package com.fraudwallet.fraud.domain;

public enum CaseStatus {
    /** Waiting for an analyst. */
    OPEN,
    /** An analyst confirmed it is fraud. This is a label usable for retraining. */
    CONFIRMED_FRAUD,
    /** An analyst decided it is legitimate. Also a label. */
    DISMISSED
}
