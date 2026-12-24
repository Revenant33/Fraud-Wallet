package com.fraudwallet.transaction.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.Test;

/** The new fraud-related moves of a transfer, and the moves they forbid. */
class TransferFraudStateTest {

    private static final Instant T0 = Instant.parse("2026-12-24T10:00:00Z");
    private static final Instant T1 = Instant.parse("2026-12-24T10:00:01Z");

    private static Transfer pending() {
        return Transfer.create(UUID.randomUUID(), "key", UUID.randomUUID(), UUID.randomUUID(), new BigDecimal("10.00"), T0);
    }

    @Test
    void aNewTransfer_hasNotBeenChecked() {
        assertThat(pending().getFraudCheck()).isNull();
    }

    @Test
    void allowAndUnchecked_areRecorded_withoutChangingTheStatus() {
        Transfer allowed = pending();
        allowed.recordFraudCheck(FraudCheck.ALLOW, T1);
        assertThat(allowed.getFraudCheck()).isEqualTo(FraudCheck.ALLOW);
        assertThat(allowed.getStatus()).isEqualTo(TransferStatus.PENDING);

        Transfer unchecked = pending();
        unchecked.recordFraudCheck(FraudCheck.UNCHECKED, T1);
        assertThat(unchecked.getFraudCheck()).isEqualTo(FraudCheck.UNCHECKED);
    }

    @Test
    void theCheckCanOnlyBeRecordedOnce() {
        Transfer transfer = pending();
        transfer.recordFraudCheck(FraudCheck.ALLOW, T1);

        assertThatThrownBy(() -> transfer.recordFraudCheck(FraudCheck.UNCHECKED, T1))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void holdAndBlock_haveTheirOwnMethods() {
        assertThatThrownBy(() -> pending().recordFraudCheck(FraudCheck.HOLD, T1))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> pending().recordFraudCheck(FraudCheck.BLOCK, T1))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void underReview_isNotFinal_andRemembersTheHold() {
        Transfer transfer = pending();
        transfer.markUnderReview(T1);

        assertThat(transfer.getStatus()).isEqualTo(TransferStatus.UNDER_REVIEW);
        assertThat(transfer.getStatus().isTerminal()).isFalse();
        assertThat(transfer.getFraudCheck()).isEqualTo(FraudCheck.HOLD);
    }

    @Test
    void blocked_failsTheTransfer_withTheFraudBlockedCode() {
        Transfer transfer = pending();
        transfer.markBlockedByFraud(T1);

        assertThat(transfer.getStatus()).isEqualTo(TransferStatus.FAILED);
        assertThat(transfer.getFailureCode()).isEqualTo("FRAUD_BLOCKED");
        assertThat(transfer.getFraudCheck()).isEqualTo(FraudCheck.BLOCK);
    }

    @Test
    void aTransferThatAlreadyLeftPending_cannotBeHeldOrBlocked() {
        Transfer debited = pending();
        debited.markDebited(T1);

        assertThatThrownBy(() -> debited.markUnderReview(T1)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> debited.markBlockedByFraud(T1)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void aTransferUnderReview_cannotBeDebited() {
        Transfer held = pending();
        held.markUnderReview(T1);

        assertThatThrownBy(() -> held.markDebited(T1)).isInstanceOf(IllegalStateException.class);
    }
}
