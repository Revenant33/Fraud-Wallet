package com.fraudwallet.transaction.service;

import com.fraudwallet.transaction.domain.Transfer;

/** The transfer after processing, and whether this call created it (false = a repeat). */
public record TransferOutcome(Transfer transfer, boolean created) {
}
