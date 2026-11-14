package com.fraudwallet.account.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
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

import com.fraudwallet.account.domain.Account;
import com.fraudwallet.account.domain.AccountNotFoundException;
import com.fraudwallet.account.domain.AccountOperation;
import com.fraudwallet.account.domain.AccountOperationRepository;
import com.fraudwallet.account.domain.AccountRepository;
import com.fraudwallet.account.domain.InsufficientFundsException;
import com.fraudwallet.account.domain.OperationIdReusedException;
import com.fraudwallet.account.domain.OperationType;

/**
 * Unit tests of the idempotency logic. Repositories are mocks: no Spring, no database.
 * (The locking itself can only be tested against a real database, see the integration test.)
 */
@ExtendWith(MockitoExtension.class)
class AccountOperationServiceTest {

    private static final Instant NOW = Instant.parse("2026-11-14T10:15:30Z");
    private static final Clock FIXED_CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);

    @Mock
    private AccountRepository accountRepository;

    @Mock
    private AccountOperationRepository operationRepository;

    private AccountOperationService service;

    @BeforeEach
    void setUp() {
        service = new AccountOperationService(accountRepository, operationRepository, FIXED_CLOCK);
    }

    @Test
    void debit_movesMoneyAndRecordsTheOperation() {
        Account account = anAccount("100.00");
        UUID operationId = UUID.randomUUID();
        when(accountRepository.findByIdForUpdate(account.getId())).thenReturn(Optional.of(account));
        when(operationRepository.findById(operationId)).thenReturn(Optional.empty());
        when(operationRepository.save(any(AccountOperation.class))).thenAnswer(call -> call.getArgument(0));

        OperationOutcome outcome = service.apply(account.getId(), operationId, OperationType.DEBIT, new BigDecimal("30.00"));

        assertThat(outcome.replayed()).isFalse();
        assertThat(account.getBalance()).isEqualByComparingTo("70.00");
        assertThat(outcome.operation().getOperationId()).isEqualTo(operationId);
        assertThat(outcome.operation().getType()).isEqualTo(OperationType.DEBIT);
        assertThat(outcome.operation().getBalanceAfter()).isEqualByComparingTo("70.00");
        assertThat(outcome.operation().getCreatedAt()).isEqualTo(NOW);
    }

    @Test
    void credit_addsMoney() {
        Account account = anAccount("100.00");
        UUID operationId = UUID.randomUUID();
        when(accountRepository.findByIdForUpdate(account.getId())).thenReturn(Optional.of(account));
        when(operationRepository.findById(operationId)).thenReturn(Optional.empty());
        when(operationRepository.save(any(AccountOperation.class))).thenAnswer(call -> call.getArgument(0));

        service.apply(account.getId(), operationId, OperationType.CREDIT, new BigDecimal("5.50"));

        assertThat(account.getBalance()).isEqualByComparingTo("105.50");
    }

    @Test
    void replay_returnsTheOriginalResultWithoutMovingMoneyAgain() {
        Account account = anAccount("70.00");
        UUID operationId = UUID.randomUUID();
        AccountOperation original = AccountOperation.record(
                operationId, account.getId(), OperationType.DEBIT,
                new BigDecimal("30.00"), new BigDecimal("70.00"), NOW);
        when(accountRepository.findByIdForUpdate(account.getId())).thenReturn(Optional.of(account));
        when(operationRepository.findById(operationId)).thenReturn(Optional.of(original));

        OperationOutcome outcome = service.apply(account.getId(), operationId, OperationType.DEBIT, new BigDecimal("30.00"));

        assertThat(outcome.replayed()).isTrue();
        assertThat(outcome.operation()).isSameAs(original);
        assertThat(account.getBalance()).isEqualByComparingTo("70.00");
        verify(operationRepository, never()).save(any(AccountOperation.class));
    }

    @Test
    void replay_comparesAmountsByValue_not_byNumberOfDecimals() {
        Account account = anAccount("70.00");
        UUID operationId = UUID.randomUUID();
        AccountOperation original = AccountOperation.record(
                operationId, account.getId(), OperationType.DEBIT,
                new BigDecimal("30.00"), new BigDecimal("70.00"), NOW);
        when(accountRepository.findByIdForUpdate(account.getId())).thenReturn(Optional.of(account));
        when(operationRepository.findById(operationId)).thenReturn(Optional.of(original));

        OperationOutcome outcome = service.apply(account.getId(), operationId, OperationType.DEBIT, new BigDecimal("30"));

        assertThat(outcome.replayed()).isTrue();
    }

    @Test
    void reusingAnOperationIdForADifferentRequest_isRejected() {
        Account account = anAccount("70.00");
        UUID operationId = UUID.randomUUID();
        AccountOperation original = AccountOperation.record(
                operationId, account.getId(), OperationType.DEBIT,
                new BigDecimal("30.00"), new BigDecimal("70.00"), NOW);
        when(accountRepository.findByIdForUpdate(account.getId())).thenReturn(Optional.of(account));
        when(operationRepository.findById(operationId)).thenReturn(Optional.of(original));

        assertThatThrownBy(() -> service.apply(account.getId(), operationId, OperationType.DEBIT, new BigDecimal("31.00")))
                .isInstanceOf(OperationIdReusedException.class);
        assertThatThrownBy(() -> service.apply(account.getId(), operationId, OperationType.CREDIT, new BigDecimal("30.00")))
                .isInstanceOf(OperationIdReusedException.class);

        assertThat(account.getBalance()).isEqualByComparingTo("70.00");
    }

    @Test
    void unknownAccount_isRejected() {
        UUID accountId = UUID.randomUUID();
        when(accountRepository.findByIdForUpdate(accountId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.apply(accountId, UUID.randomUUID(), OperationType.DEBIT, BigDecimal.TEN))
                .isInstanceOf(AccountNotFoundException.class);
    }

    @Test
    void insufficientFunds_isRejectedAndNothingIsRecorded() {
        Account account = anAccount("10.00");
        UUID operationId = UUID.randomUUID();
        when(accountRepository.findByIdForUpdate(account.getId())).thenReturn(Optional.of(account));
        when(operationRepository.findById(operationId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.apply(account.getId(), operationId, OperationType.DEBIT, new BigDecimal("500.00")))
                .isInstanceOf(InsufficientFundsException.class);

        assertThat(account.getBalance()).isEqualByComparingTo("10.00");
        verify(operationRepository, never()).save(any(AccountOperation.class));
    }

    private static Account anAccount(String balance) {
        return Account.open(UUID.randomUUID(), "FW000000000001", "EUR", new BigDecimal(balance), NOW);
    }
}
