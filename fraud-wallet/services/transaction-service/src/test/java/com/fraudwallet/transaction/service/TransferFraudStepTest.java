package com.fraudwallet.transaction.service;

import static org.assertj.core.api.Assertions.assertThat;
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
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.fraudwallet.transaction.client.AccountClient;
import com.fraudwallet.transaction.client.AccountServiceUnavailableException;
import com.fraudwallet.transaction.client.FraudChecker;
import com.fraudwallet.transaction.client.FraudVerdict;
import com.fraudwallet.transaction.client.OperationResult;
import com.fraudwallet.transaction.domain.FraudCheck;
import com.fraudwallet.transaction.domain.Transfer;
import com.fraudwallet.transaction.domain.TransferRepository;
import com.fraudwallet.transaction.domain.TransferStatus;

/** What the transfer does with each answer of the fraud check, with mocks only. */
@ExtendWith(MockitoExtension.class)
class TransferFraudStepTest {

    private static final Instant NOW = Instant.parse("2026-12-24T10:00:00Z");
    private static final UUID FROM = UUID.randomUUID();
    private static final UUID TO = UUID.randomUUID();
    private static final BigDecimal AMOUNT = new BigDecimal("25.00");
    private static final OperationResult OK =
            new OperationResult(UUID.randomUUID(), UUID.randomUUID(), "DEBIT", AMOUNT, BigDecimal.ONE, false);

    @Mock
    private TransferRepository transfers;

    @Mock
    private AccountClient accounts;

    @Mock
    private FraudChecker fraud;

    private TransferService service;

    @BeforeEach
    void setUp() {
        lenient().when(transfers.save(any(Transfer.class))).thenAnswer(call -> call.getArgument(0));
        lenient().when(transfers.saveAndFlush(any(Transfer.class))).thenAnswer(call -> call.getArgument(0));
        service = new TransferService(transfers, accounts, Clock.fixed(NOW, ZoneOffset.UTC), fraud);
    }

    private void accountsWork() {
        when(accounts.debit(any(), any(), any())).thenReturn(OK);
        when(accounts.credit(any(), any(), any())).thenReturn(OK);
    }

    @Test
    void allow_thePaymentGoesThrough_andTheCheckIsRemembered() {
        when(fraud.check(any(UUID.class), eq(FROM), eq(TO), eq(AMOUNT))).thenReturn(Optional.of(FraudVerdict.ALLOW));
        accountsWork();

        Transfer transfer = service.create("k1", FROM, TO, AMOUNT).transfer();

        assertThat(transfer.getStatus()).isEqualTo(TransferStatus.COMPLETED);
        assertThat(transfer.getFraudCheck()).isEqualTo(FraudCheck.ALLOW);
    }

    @Test
    void hold_theTransferWaitsUnderReview_andNoMoneyMoves() {
        when(fraud.check(any(UUID.class), eq(FROM), eq(TO), eq(AMOUNT))).thenReturn(Optional.of(FraudVerdict.HOLD));

        Transfer transfer = service.create("k2", FROM, TO, AMOUNT).transfer();

        assertThat(transfer.getStatus()).isEqualTo(TransferStatus.UNDER_REVIEW);
        assertThat(transfer.getFraudCheck()).isEqualTo(FraudCheck.HOLD);
        verifyNoInteractions(accounts);
    }

    @Test
    void block_theTransferFailsWithFraudBlocked_andNoMoneyMoves() {
        when(fraud.check(any(UUID.class), eq(FROM), eq(TO), eq(AMOUNT))).thenReturn(Optional.of(FraudVerdict.BLOCK));

        Transfer transfer = service.create("k3", FROM, TO, AMOUNT).transfer();

        assertThat(transfer.getStatus()).isEqualTo(TransferStatus.FAILED);
        assertThat(transfer.getFailureCode()).isEqualTo("FRAUD_BLOCKED");
        assertThat(transfer.getFraudCheck()).isEqualTo(FraudCheck.BLOCK);
        verifyNoInteractions(accounts);
    }

    @Test
    void ifTheCheckCannotAnswer_theTransferGoesAheadMarkedUnchecked() {
        when(fraud.check(any(UUID.class), eq(FROM), eq(TO), eq(AMOUNT))).thenReturn(Optional.empty());
        accountsWork();

        Transfer transfer = service.create("k4", FROM, TO, AMOUNT).transfer();

        assertThat(transfer.getStatus()).isEqualTo(TransferStatus.COMPLETED);
        assertThat(transfer.getFraudCheck()).isEqualTo(FraudCheck.UNCHECKED);
    }

    @Test
    void aResumedTransfer_isNotCheckedASecondTime() {
        when(fraud.check(any(UUID.class), eq(FROM), eq(TO), eq(AMOUNT))).thenReturn(Optional.of(FraudVerdict.ALLOW));
        when(accounts.debit(any(), any(), any()))
                .thenThrow(new AccountServiceUnavailableException("down")) // first attempt: stays PENDING
                .thenReturn(OK);
        when(accounts.credit(any(), any(), any())).thenReturn(OK);

        Transfer first = service.create("k5", FROM, TO, AMOUNT).transfer();
        assertThat(first.getStatus()).isEqualTo(TransferStatus.PENDING);
        when(transfers.findByIdempotencyKey("k5")).thenReturn(Optional.of(first));

        Transfer second = service.create("k5", FROM, TO, AMOUNT).transfer();

        assertThat(second.getStatus()).isEqualTo(TransferStatus.COMPLETED);
        verify(fraud, times(1)).check(any(), any(), any(), any());
    }

    @Test
    void aTransferUnderReview_staysUnderReview_whenTheSameRequestIsSentAgain() {
        when(fraud.check(any(UUID.class), eq(FROM), eq(TO), eq(AMOUNT))).thenReturn(Optional.of(FraudVerdict.HOLD));
        Transfer held = service.create("k6", FROM, TO, AMOUNT).transfer();
        when(transfers.findByIdempotencyKey("k6")).thenReturn(Optional.of(held));

        TransferOutcome again = service.create("k6", FROM, TO, AMOUNT);

        assertThat(again.created()).isFalse();
        assertThat(again.transfer().getStatus()).isEqualTo(TransferStatus.UNDER_REVIEW);
        verify(fraud, times(1)).check(any(), any(), any(), any());
        verify(accounts, never()).debit(any(), any(), any());
    }
}
