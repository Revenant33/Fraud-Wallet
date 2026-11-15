package com.fraudwallet.transaction.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** The life cycle of a transfer, tested without Spring and without a database. */
class TransferTest {

    private static final Instant T0 = Instant.parse("2026-11-15T10:00:00Z");
    private static final Instant T1 = Instant.parse("2026-11-15T10:00:05Z");
    private static final UUID FROM = UUID.randomUUID();
    private static final UUID TO = UUID.randomUUID();

    @Test
    void aNewTransfer_isPending_withZeroAttempts() {
        Transfer transfer = aTransfer("25.5");

        assertThat(transfer.getStatus()).isEqualTo(TransferStatus.PENDING);
        assertThat(transfer.getAttempts()).isZero();
        assertThat(transfer.getAmount()).isEqualTo(new BigDecimal("25.50")); // normalised to 2 decimals
        assertThat(transfer.getCreatedAt()).isEqualTo(T0);
    }

    @Test
    void happyPath_pendingToDebitedToCompleted() {
        Transfer transfer = aTransfer("10.00");

        transfer.markDebited(T1);
        assertThat(transfer.getStatus()).isEqualTo(TransferStatus.DEBITED);

        transfer.markCompleted(T1);
        assertThat(transfer.getStatus()).isEqualTo(TransferStatus.COMPLETED);
        assertThat(transfer.getStatus().isTerminal()).isTrue();
        assertThat(transfer.getUpdatedAt()).isEqualTo(T1);
    }

    @Test
    void refusedDebit_endsFailedWithItsCode() {
        Transfer transfer = aTransfer("10.00");

        transfer.markFailed("INSUFFICIENT_FUNDS", T1);

        assertThat(transfer.getStatus()).isEqualTo(TransferStatus.FAILED);
        assertThat(transfer.getFailureCode()).isEqualTo("INSUFFICIENT_FUNDS");
    }

    @Test
    void refusedCredit_goesThroughRefundingAndKeepsTheCode() {
        Transfer transfer = aTransfer("10.00");
        transfer.markDebited(T1);

        transfer.markRefunding("ACCOUNT_NOT_ACTIVE", T1);
        assertThat(transfer.getStatus()).isEqualTo(TransferStatus.REFUNDING);
        assertThat(transfer.getStatus().isTerminal()).isFalse();

        transfer.markRefunded(T1);
        assertThat(transfer.getStatus()).isEqualTo(TransferStatus.FAILED);
        assertThat(transfer.getFailureCode()).isEqualTo("ACCOUNT_NOT_ACTIVE");
    }

    @Test
    void impossibleTransitions_areRefused() {
        Transfer pending = aTransfer("10.00");
        assertThatThrownBy(() -> pending.markCompleted(T1)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> pending.markRefunding("X", T1)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> pending.markRefunded(T1)).isInstanceOf(IllegalStateException.class);

        Transfer completed = aTransfer("10.00");
        completed.markDebited(T1);
        completed.markCompleted(T1);
        assertThatThrownBy(() -> completed.markDebited(T1)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> completed.markFailed("X", T1)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void anAttemptFailure_keepsTheStatus_countsAndRemembersTheError() {
        Transfer transfer = aTransfer("10.00");

        transfer.recordAttemptFailure("timeout", T1);
        transfer.recordAttemptFailure("timeout again", T1);

        assertThat(transfer.getStatus()).isEqualTo(TransferStatus.PENDING);
        assertThat(transfer.getAttempts()).isEqualTo(2);
        assertThat(transfer.getLastError()).isEqualTo("timeout again");
    }

    @Test
    void aVeryLongError_isTruncatedToWhatTheColumnCanHold() {
        Transfer transfer = aTransfer("10.00");

        transfer.recordAttemptFailure("x".repeat(2000), T1);

        assertThat(transfer.getLastError()).hasSize(500);
    }

    @Test
    void progress_clearsTheLastError() {
        Transfer transfer = aTransfer("10.00");
        transfer.recordAttemptFailure("timeout", T1);

        transfer.markDebited(T1);

        assertThat(transfer.getLastError()).isNull();
    }

    @Test
    void isSameRequest_comparesAmountsByValue() {
        Transfer transfer = aTransfer("10.00");

        assertThat(transfer.isSameRequest(FROM, TO, new BigDecimal("10"))).isTrue();
        assertThat(transfer.isSameRequest(FROM, TO, new BigDecimal("10.01"))).isFalse();
        assertThat(transfer.isSameRequest(TO, FROM, new BigDecimal("10.00"))).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "-1", "0.001"})
    void invalidAmounts_areRefused(String amount) {
        assertThatThrownBy(() -> aTransfer(amount)).isInstanceOf(InvalidTransferException.class);
    }

    @Test
    void sameSourceAndDestination_isRefused() {
        assertThatThrownBy(() -> Transfer.create(UUID.randomUUID(), "key", FROM, FROM, BigDecimal.TEN, T0))
                .isInstanceOf(InvalidTransferException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "   "})
    void blankKeys_areRefused(String key) {
        assertThatThrownBy(() -> Transfer.create(UUID.randomUUID(), key, FROM, TO, BigDecimal.TEN, T0))
                .isInstanceOf(InvalidTransferException.class);
    }

    @Test
    void aKeyLongerThan64Characters_isRefused() {
        assertThatThrownBy(() -> Transfer.create(UUID.randomUUID(), "k".repeat(65), FROM, TO, BigDecimal.TEN, T0))
                .isInstanceOf(InvalidTransferException.class);
    }

    private static Transfer aTransfer(String amount) {
        return Transfer.create(UUID.randomUUID(), "key-1", FROM, TO, new BigDecimal(amount), T0);
    }
}
