package com.fraudwallet.account.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.fraudwallet.account.domain.Account;
import com.fraudwallet.account.domain.AccountNotFoundException;
import com.fraudwallet.account.domain.AccountRepository;
import com.fraudwallet.account.domain.AccountStatus;

/**
 * Unit test: no Spring, no database. The repository is a mock, so this runs in milliseconds
 * and only checks the service's own logic.
 */
@ExtendWith(MockitoExtension.class)
class AccountServiceTest {

    private static final Clock FIXED_CLOCK =
            Clock.fixed(Instant.parse("2026-11-14T10:15:30.123456789Z"), ZoneOffset.UTC);

    @Mock
    private AccountRepository accountRepository;

    private AccountService accountService;

    @BeforeEach
    void setUp() {
        accountService = new AccountService(accountRepository, FIXED_CLOCK);
    }

    @Test
    void create_withoutDeposit_opensAnActiveAccountWithZeroBalance() {
        when(accountRepository.existsByAccountNumber(anyString())).thenReturn(false);
        when(accountRepository.save(any(Account.class))).thenAnswer(call -> call.getArgument(0));
        UUID ownerId = UUID.randomUUID();

        Account account = accountService.create(ownerId, null);

        assertThat(account.getOwnerId()).isEqualTo(ownerId);
        assertThat(account.getStatus()).isEqualTo(AccountStatus.ACTIVE);
        assertThat(account.getCurrency()).isEqualTo("EUR");
        assertThat(account.getBalance()).isEqualByComparingTo("0");
        assertThat(account.getAccountNumber()).matches("FW\\d{12}");
    }

    @Test
    void create_withDeposit_setsTheBalanceWithTwoDecimals() {
        when(accountRepository.existsByAccountNumber(anyString())).thenReturn(false);
        when(accountRepository.save(any(Account.class))).thenAnswer(call -> call.getArgument(0));

        Account account = accountService.create(UUID.randomUUID(), new BigDecimal("100"));

        assertThat(account.getBalance().toPlainString()).isEqualTo("100.00");
    }

    @Test
    void create_stampsTheCreationTimeFromTheClockCutToMicroseconds() {
        when(accountRepository.existsByAccountNumber(anyString())).thenReturn(false);
        when(accountRepository.save(any(Account.class))).thenAnswer(call -> call.getArgument(0));

        Account account = accountService.create(UUID.randomUUID(), null);

        assertThat(account.getCreatedAt()).isEqualTo(Instant.parse("2026-11-14T10:15:30.123456Z"));
    }

    @Test
    void create_generatesANewNumberWhenTheFirstOneIsTaken() {
        when(accountRepository.existsByAccountNumber(anyString())).thenReturn(true, false);
        when(accountRepository.save(any(Account.class))).thenAnswer(call -> call.getArgument(0));

        accountService.create(UUID.randomUUID(), null);

        verify(accountRepository, times(2)).existsByAccountNumber(anyString());
    }

    @Test
    void get_returnsTheAccountWhenItExists() {
        Account account = anAccount(UUID.randomUUID(), "FW000000000001");
        when(accountRepository.findById(account.getId())).thenReturn(Optional.of(account));

        assertThat(accountService.get(account.getId())).isSameAs(account);
    }

    @Test
    void get_throwsWhenTheAccountDoesNotExist() {
        UUID unknownId = UUID.randomUUID();
        when(accountRepository.findById(unknownId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> accountService.get(unknownId))
                .isInstanceOf(AccountNotFoundException.class);
    }

    @Test
    void listByOwner_returnsWhatTheRepositoryFinds() {
        UUID ownerId = UUID.randomUUID();
        List<Account> accounts = List.of(anAccount(ownerId, "FW000000000001"), anAccount(ownerId, "FW000000000002"));
        when(accountRepository.findAllByOwnerIdOrderByCreatedAtAsc(ownerId)).thenReturn(accounts);

        assertThat(accountService.listByOwner(ownerId)).containsExactlyElementsOf(accounts);
    }

    private static Account anAccount(UUID ownerId, String accountNumber) {
        return Account.open(ownerId, accountNumber, "EUR", BigDecimal.TEN, Instant.parse("2026-11-14T10:00:00Z"));
    }
}
