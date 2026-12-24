package com.fraudwallet.transaction.service;

import com.fraudwallet.transaction.domain.Transfer;

/** Saves a transfer that has just been completed. */
@FunctionalInterface
public interface CompletionRecorder {

    Transfer saveCompleted(Transfer completed);
}
