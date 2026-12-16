package com.fraudwallet.account.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.fraudwallet.account.domain.Account;
import com.fraudwallet.account.domain.AccountNotFoundException;
import com.fraudwallet.account.domain.AccountRepository;

/** An account can only be read by its owner. No Spring, no database. */
class AccountOwnershipTest {

    private final AccountRepository repository = mock(AccountRepository.class);
    private final AccountService service = new AccountService(repository, Clock.systemUTC());

    @Test
    void theOwnerGetsTheAccount() {
        UUID owner = UUID.randomUUID();
        Account account = Account.open(owner, "FW000000000001", "EUR", new BigDecimal("10.00"), Instant.now());
        when(repository.findById(account.getId())).thenReturn(Optional.of(account));

        assertThat(service.getForOwner(account.getId(), owner)).isSameAs(account);
    }

    @Test
    void anotherUserGetsTheSameAnswerAsForAnUnknownAccount() {
        Account account = Account.open(UUID.randomUUID(), "FW000000000001", "EUR", new BigDecimal("10.00"), Instant.now());
        when(repository.findById(account.getId())).thenReturn(Optional.of(account));

        assertThatThrownBy(() -> service.getForOwner(account.getId(), UUID.randomUUID()))
                .isInstanceOf(AccountNotFoundException.class);
    }
}
