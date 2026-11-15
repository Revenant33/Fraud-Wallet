package com.fraudwallet.transaction.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;

import com.fraudwallet.transaction.client.AccountClient;
import com.fraudwallet.transaction.client.AccountRejectedException;
import com.fraudwallet.transaction.client.AccountServiceUnavailableException;
import com.fraudwallet.transaction.client.OperationResult;
import com.fraudwallet.transaction.domain.IdempotencyKeyReusedException;
import com.fraudwallet.transaction.domain.Transfer;
import com.fraudwallet.transaction.domain.TransferNotFoundException;
import com.fraudwallet.transaction.domain.TransferRepository;
import com.fraudwallet.transaction.domain.TransferStatus;

/**
 * The transfer logic with a mocked account-service client and a mocked repository: no Spring,
 * no network, no database. Every way a call can end is exercised here.
 */
@ExtendWith(MockitoExtension.class)
class TransferServiceTest {

    private static final Instant NOW = Instant.parse("2026-11-15T10:00:00Z");
    private static final UUID FROM = UUID.randomUUID();
    private static final UUID TO = UUID.randomUUID();
    private static final BigDecimal AMOUNT = new BigDecimal("25.00");
    private static final OperationResult OK =
            new OperationResult(UUID.randomUUID(), UUID.randomUUID(), "DEBIT", AMOUNT, BigDecimal.ONE, false);

    @Mock
    private TransferRepository transfers;

    @Mock
    private AccountClient accounts;

    private TransferService service;

    @BeforeEach
    void setUp() {
        // Saving returns what was passed in, like the real repository does.
        lenient().when(transfers.save(any(Transfer.class))).thenAnswer(call -> call.getArgument(0));
        lenient().when(transfers.saveAndFlush(any(Transfer.class))).thenAnswer(call -> call.getArgument(0));
        service = new TransferService(transfers, accounts, Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @Test
    void happyPath_debitsThenCredits_andCompletes() {
        when(accounts.debit(any(), any(), any())).thenReturn(OK);
        when(accounts.credit(any(), any(), any())).thenReturn(OK);

        TransferOutcome outcome = service.create("key-1", FROM, TO, AMOUNT);

        assertThat(outcome.created()).isTrue();
        assertThat(outcome.transfer().getStatus()).isEqualTo(TransferStatus.COMPLETED);

        UUID transferId = outcome.transfer().getId();
        verify(accounts).debit(FROM, OperationIds.debit(transferId), AMOUNT);
        verify(accounts).credit(TO, OperationIds.credit(transferId), AMOUNT);
    }

    @Test
    void operationIds_areStableForATransfer_andDifferentPerStep() {
        UUID transferId = UUID.randomUUID();

        assertThat(OperationIds.debit(transferId)).isEqualTo(OperationIds.debit(transferId));
        assertThat(OperationIds.debit(transferId))
                .isNotEqualTo(OperationIds.credit(transferId))
                .isNotEqualTo(OperationIds.refund(transferId));
        assertThat(OperationIds.credit(transferId)).isNotEqualTo(OperationIds.refund(transferId));
        assertThat(OperationIds.debit(transferId)).isNotEqualTo(OperationIds.debit(UUID.randomUUID()));
    }

    @Test
    void refusedDebit_failsTheTransfer_andNeverCredits() {
        when(accounts.debit(any(), any(), any())).thenThrow(new AccountRejectedException("INSUFFICIENT_FUNDS"));

        TransferOutcome outcome = service.create("key-1", FROM, TO, AMOUNT);

        assertThat(outcome.transfer().getStatus()).isEqualTo(TransferStatus.FAILED);
        assertThat(outcome.transfer().getFailureCode()).isEqualTo("INSUFFICIENT_FUNDS");
        verify(accounts, never()).credit(any(), any(), any());
    }

    @Test
    void refusedCredit_refundsTheSource_andFails() {
        when(accounts.debit(any(), any(), any())).thenReturn(OK);
        when(accounts.credit(eq(TO), any(), any())).thenThrow(new AccountRejectedException("ACCOUNT_NOT_ACTIVE"));
        when(accounts.credit(eq(FROM), any(), any())).thenReturn(OK);

        TransferOutcome outcome = service.create("key-1", FROM, TO, AMOUNT);

        assertThat(outcome.transfer().getStatus()).isEqualTo(TransferStatus.FAILED);
        assertThat(outcome.transfer().getFailureCode()).isEqualTo("ACCOUNT_NOT_ACTIVE");
        UUID transferId = outcome.transfer().getId();
        verify(accounts).credit(FROM, OperationIds.refund(transferId), AMOUNT);
    }

    @Test
    void refusedRefund_leavesTheTransferRefunding_forAHuman() {
        when(accounts.debit(any(), any(), any())).thenReturn(OK);
        when(accounts.credit(eq(TO), any(), any())).thenThrow(new AccountRejectedException("ACCOUNT_NOT_ACTIVE"));
        when(accounts.credit(eq(FROM), any(), any())).thenThrow(new AccountRejectedException("ACCOUNT_NOT_ACTIVE"));

        TransferOutcome outcome = service.create("key-1", FROM, TO, AMOUNT);

        assertThat(outcome.transfer().getStatus()).isEqualTo(TransferStatus.REFUNDING);
        assertThat(outcome.transfer().getAttempts()).isEqualTo(1);
        assertThat(outcome.transfer().getLastError()).contains("REFUND_REJECTED");
    }

    @Test
    void unavailableDebit_leavesTheTransferPending_andNeverCredits() {
        when(accounts.debit(any(), any(), any())).thenThrow(new AccountServiceUnavailableException("timeout"));

        TransferOutcome outcome = service.create("key-1", FROM, TO, AMOUNT);

        assertThat(outcome.created()).isTrue();
        assertThat(outcome.transfer().getStatus()).isEqualTo(TransferStatus.PENDING);
        assertThat(outcome.transfer().getAttempts()).isEqualTo(1);
        assertThat(outcome.transfer().getLastError()).isEqualTo("timeout");
        verify(accounts, never()).credit(any(), any(), any());
    }

    @Test
    void unavailableCredit_leavesTheTransferDebited_withoutRefunding() {
        when(accounts.debit(any(), any(), any())).thenReturn(OK);
        when(accounts.credit(any(), any(), any())).thenThrow(new AccountServiceUnavailableException("timeout"));

        TransferOutcome outcome = service.create("key-1", FROM, TO, AMOUNT);

        assertThat(outcome.transfer().getStatus()).isEqualTo(TransferStatus.DEBITED);
        // Only the failed credit was attempted: no refund, since we do not know it failed for good.
        verify(accounts, times(1)).credit(any(), any(), any());
    }

    @Test
    void resumingADebitedTransfer_doesNotDebitAgain() {
        Transfer existing = Transfer.create(UUID.randomUUID(), "key-1", FROM, TO, AMOUNT, NOW);
        existing.markDebited(NOW);
        when(transfers.findByIdempotencyKey("key-1")).thenReturn(Optional.of(existing));
        when(accounts.credit(any(), any(), any())).thenReturn(OK);

        TransferOutcome outcome = service.create("key-1", FROM, TO, AMOUNT);

        assertThat(outcome.created()).isFalse();
        assertThat(outcome.transfer().getStatus()).isEqualTo(TransferStatus.COMPLETED);
        verify(accounts, never()).debit(any(), any(), any());
    }

    @Test
    void resumingARefundingTransfer_finishesTheRefund() {
        Transfer existing = Transfer.create(UUID.randomUUID(), "key-1", FROM, TO, AMOUNT, NOW);
        existing.markDebited(NOW);
        existing.markRefunding("ACCOUNT_NOT_ACTIVE", NOW);
        when(transfers.findByIdempotencyKey("key-1")).thenReturn(Optional.of(existing));
        when(accounts.credit(any(), any(), any())).thenReturn(OK);

        TransferOutcome outcome = service.create("key-1", FROM, TO, AMOUNT);

        assertThat(outcome.transfer().getStatus()).isEqualTo(TransferStatus.FAILED);
        ArgumentCaptor<UUID> accountCaptor = ArgumentCaptor.forClass(UUID.class);
        verify(accounts).credit(accountCaptor.capture(), any(), any());
        assertThat(accountCaptor.getValue()).isEqualTo(FROM);
    }

    @Test
    void aFinishedTransfer_isReturnedAsIs_withoutCallingAccountService() {
        Transfer existing = Transfer.create(UUID.randomUUID(), "key-1", FROM, TO, AMOUNT, NOW);
        existing.markDebited(NOW);
        existing.markCompleted(NOW);
        when(transfers.findByIdempotencyKey("key-1")).thenReturn(Optional.of(existing));

        TransferOutcome outcome = service.create("key-1", FROM, TO, AMOUNT);

        assertThat(outcome.created()).isFalse();
        assertThat(outcome.transfer().getStatus()).isEqualTo(TransferStatus.COMPLETED);
        verifyNoInteractions(accounts);
    }

    @Test
    void theSameKeyForADifferentRequest_isRefused() {
        Transfer existing = Transfer.create(UUID.randomUUID(), "key-1", FROM, TO, AMOUNT, NOW);
        when(transfers.findByIdempotencyKey("key-1")).thenReturn(Optional.of(existing));

        assertThatThrownBy(() -> service.create("key-1", FROM, TO, new BigDecimal("26.00")))
                .isInstanceOf(IdempotencyKeyReusedException.class);
        verifyNoInteractions(accounts);
    }

    @Test
    void aRaceOnTheSameKey_resumesTheWinner_insteadOfFailing() {
        Transfer winner = Transfer.create(UUID.randomUUID(), "key-1", FROM, TO, AMOUNT, NOW);
        winner.markDebited(NOW);
        winner.markCompleted(NOW);
        when(transfers.findByIdempotencyKey("key-1")).thenReturn(Optional.empty(), Optional.of(winner));
        when(transfers.saveAndFlush(any(Transfer.class))).thenThrow(new DataIntegrityViolationException("duplicate key"));

        TransferOutcome outcome = service.create("key-1", FROM, TO, AMOUNT);

        assertThat(outcome.created()).isFalse();
        assertThat(outcome.transfer()).isSameAs(winner);
        verifyNoInteractions(accounts);
    }

    @Test
    void get_returnsTheTransfer_orFailsWhenUnknown() {
        Transfer existing = Transfer.create(UUID.randomUUID(), "key-1", FROM, TO, AMOUNT, NOW);
        when(transfers.findById(existing.getId())).thenReturn(Optional.of(existing));
        UUID unknown = UUID.randomUUID();
        when(transfers.findById(unknown)).thenReturn(Optional.empty());

        assertThat(service.get(existing.getId())).isSameAs(existing);
        assertThatThrownBy(() -> service.get(unknown)).isInstanceOf(TransferNotFoundException.class);
    }
}
