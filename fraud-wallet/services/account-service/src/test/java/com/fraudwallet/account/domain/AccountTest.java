package com.fraudwallet.account.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * The business rules of an account, tested without Spring and without a database.
 */
class AccountTest {

    private static final Instant NOW = Instant.parse("2026-11-14T10:00:00Z");

    @Test
    void debit_reducesTheBalance() {
        Account account = accountWith("100.00");

        account.debit(new BigDecimal("30.25"));

        assertThat(account.getBalance()).isEqualByComparingTo("69.75");
    }

    @Test
    void debit_ofTheWholeBalance_isAllowed() {
        Account account = accountWith("100.00");

        account.debit(new BigDecimal("100.00"));

        assertThat(account.getBalance()).isEqualByComparingTo("0");
    }

    @Test
    void debit_beyondTheBalance_isRejectedAndLeavesTheBalanceUntouched() {
        Account account = accountWith("100.00");

        assertThatThrownBy(() -> account.debit(new BigDecimal("100.01")))
                .isInstanceOf(InsufficientFundsException.class);

        assertThat(account.getBalance()).isEqualByComparingTo("100.00");
    }

    @Test
    void debit_onAFrozenAccount_isRejected() {
        Account account = accountWith("100.00");
        account.freeze();

        assertThatThrownBy(() -> account.debit(BigDecimal.ONE))
                .isInstanceOf(AccountNotActiveException.class);

        assertThat(account.getBalance()).isEqualByComparingTo("100.00");
    }

    @Test
    void freeze_isRepeatable_andUnfreezeGivesBackTheRightToPay() {
        Account account = accountWith("100.00");

        account.freeze();
        account.freeze();
        assertThat(account.getStatus()).isEqualTo(AccountStatus.FROZEN);

        account.unfreeze();
        assertThat(account.getStatus()).isEqualTo(AccountStatus.ACTIVE);
        account.debit(BigDecimal.ONE); // can pay again
        assertThat(account.getBalance()).isEqualByComparingTo("99.00");
    }

    @Test
    void aClosedAccount_cannotBeFrozenOrUnfrozen() {
        Account account = accountWith("0.00");
        account.close();

        assertThatThrownBy(account::freeze).isInstanceOf(AccountNotActiveException.class);
        assertThatThrownBy(account::unfreeze).isInstanceOf(AccountNotActiveException.class);
        assertThat(account.getStatus()).isEqualTo(AccountStatus.CLOSED);
    }

    @Test
    void credit_increasesTheBalance() {
        Account account = accountWith("100.00");

        account.credit(new BigDecimal("0.05"));

        assertThat(account.getBalance()).isEqualByComparingTo("100.05");
    }

    @Test
    void credit_onAFrozenAccount_isAllowed_soRefundsAlwaysWork() {
        Account account = accountWith("100.00");
        account.freeze();

        account.credit(new BigDecimal("10.00"));

        assertThat(account.getBalance()).isEqualByComparingTo("110.00");
    }

    @Test
    void credit_onAClosedAccount_isRejected() {
        Account account = accountWith("0.00");
        account.close();

        assertThatThrownBy(() -> account.credit(BigDecimal.ONE))
                .isInstanceOf(AccountNotActiveException.class);
    }

    @Test
    void close_isRefusedWhileMoneyRemains() {
        Account account = accountWith("0.01");

        assertThatThrownBy(account::close).isInstanceOf(IllegalStateException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "-1", "0.001"})
    void invalidAmounts_areRejectedForDebitAndCredit(String amount) {
        Account account = accountWith("100.00");
        BigDecimal invalid = new BigDecimal(amount);

        assertThatThrownBy(() -> account.debit(invalid)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> account.credit(invalid)).isInstanceOf(IllegalArgumentException.class);
        assertThat(account.getBalance()).isEqualByComparingTo("100.00");
    }

    private static Account accountWith(String balance) {
        return Account.open(UUID.randomUUID(), "FW000000000001", "EUR", new BigDecimal(balance), NOW);
    }
}
