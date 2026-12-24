package com.fraudwallet.fraud.domain;

/** What to do with a transfer. Declared from least to most severe, so the worst one wins. */
public enum Decision {
    /** Let the transfer go through. */
    ALLOW,
    /** Hold the transfer: an analyst must approve it first. */
    HOLD,
    /** Refuse the transfer. */
    BLOCK;

    public Decision worst(Decision other) {
        return this.compareTo(other) >= 0 ? this : other;
    }
}
