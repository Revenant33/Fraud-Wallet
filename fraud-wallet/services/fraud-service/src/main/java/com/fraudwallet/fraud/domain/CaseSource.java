package com.fraudwallet.fraud.domain;

public enum CaseSource {
    /** Opened because the model gave a high score after the transfer completed. */
    MODEL,
    /** Opened because the rules held the transfer before it moved. */
    RULES
}
