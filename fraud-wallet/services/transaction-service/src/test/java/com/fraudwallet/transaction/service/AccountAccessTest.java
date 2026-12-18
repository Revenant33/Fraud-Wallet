package com.fraudwallet.transaction.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.fraudwallet.transaction.client.AccountClient;
import com.fraudwallet.transaction.client.AccountServiceUnavailableException;
import com.fraudwallet.transaction.client.AccountSummary;
import com.fraudwallet.transaction.domain.AccountAccessDeniedException;

class AccountAccessTest {

    private final AccountClient client = mock(AccountClient.class);
    private final AccountAccess access = new AccountAccess(client);
    private final UUID account = UUID.randomUUID();
    private final UUID owner = UUID.randomUUID();

    @Test
    void theOwnerIsAccepted_anotherUserIsNot() {
        when(client.findAccount(account)).thenReturn(Optional.of(new AccountSummary(account, owner, "ACTIVE")));

        assertThat(access.owns(account, owner)).isTrue();
        assertThat(access.owns(account, UUID.randomUUID())).isFalse();
    }

    @Test
    void anUnknownAccount_isRefused_likeAWrongOwner() {
        when(client.findAccount(account)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> access.requireOwner(account, owner))
                .isInstanceOf(AccountAccessDeniedException.class);
    }

    @Test
    void aKnownOwner_isRemembered_soAccountServiceIsAskedOnce() {
        when(client.findAccount(account)).thenReturn(Optional.of(new AccountSummary(account, owner, "ACTIVE")));

        access.owns(account, owner);
        access.owns(account, owner);

        verify(client, times(1)).findAccount(account);
    }

    @Test
    void anOwnerRememberedEarlier_stillWorksWhenAccountServiceIsDown() {
        when(client.findAccount(account))
                .thenReturn(Optional.of(new AccountSummary(account, owner, "ACTIVE")))
                .thenThrow(new AccountServiceUnavailableException("down"));

        access.owns(account, owner);

        assertThat(access.owns(account, owner)).isTrue();
    }

    @Test
    void anAccountNeverSeen_failsClosed_whenAccountServiceIsDown() {
        when(client.findAccount(account)).thenThrow(new AccountServiceUnavailableException("down"));

        assertThatThrownBy(() -> access.owns(account, owner))
                .isInstanceOf(AccountServiceUnavailableException.class);
    }

    @Test
    void aNotFoundAnswer_isNotRemembered() {
        when(client.findAccount(account))
                .thenReturn(Optional.empty())
                .thenReturn(Optional.of(new AccountSummary(account, owner, "ACTIVE")));

        assertThat(access.owns(account, owner)).isFalse();
        assertThat(access.owns(account, owner)).isTrue();
    }
}
