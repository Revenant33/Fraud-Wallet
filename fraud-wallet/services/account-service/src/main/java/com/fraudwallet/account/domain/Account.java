package com.fraudwallet.account.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

/**
 * A customer's account. Instances are created only through {@link #open}, so an
 * account can never exist in an invalid state (for example with a negative balance).
 */
@Entity
@Table(name = "accounts")
public class Account {

    @Id
    private UUID id;

    @Column(name = "owner_id", nullable = false, updatable = false)
    private UUID ownerId;

    @Column(name = "account_number", nullable = false, updatable = false, length = 20)
    private String accountNumber;

    @Column(nullable = false, updatable = false, length = 3)
    private String currency;

    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal balance;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private AccountStatus status;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    /**
     * Optimistic locking: if two requests change the same account at once, the second
     * one fails instead of silently overwriting the first. A wrapper type (not long) lets
     * Spring Data see that a new, unsaved account is "new" and INSERT it directly.
     */
    @Version
    private Long version;

    /** Required by JPA. */
    protected Account() {
    }

    private Account(UUID id, UUID ownerId, String accountNumber, String currency,
                    BigDecimal balance, AccountStatus status, Instant createdAt) {
        this.id = id;
        this.ownerId = ownerId;
        this.accountNumber = accountNumber;
        this.currency = currency;
        this.balance = balance;
        this.status = status;
        this.createdAt = createdAt;
    }

    public static Account open(UUID ownerId, String accountNumber, String currency,
                               BigDecimal openingBalance, Instant now) {
        Objects.requireNonNull(ownerId, "ownerId");
        Objects.requireNonNull(accountNumber, "accountNumber");
        Objects.requireNonNull(currency, "currency");
        Objects.requireNonNull(openingBalance, "openingBalance");
        Objects.requireNonNull(now, "now");
        if (openingBalance.signum() < 0) {
            throw new IllegalArgumentException("Opening balance cannot be negative");
        }
        return new Account(
                UUID.randomUUID(),
                ownerId,
                accountNumber,
                currency,
                // Always 2 decimals. UNNECESSARY = fail loudly rather than round money silently.
                openingBalance.setScale(2, RoundingMode.UNNECESSARY),
                AccountStatus.ACTIVE,
                now);
    }

    public UUID getId() {
        return id;
    }

    public UUID getOwnerId() {
        return ownerId;
    }

    public String getAccountNumber() {
        return accountNumber;
    }

    public String getCurrency() {
        return currency;
    }

    public BigDecimal getBalance() {
        return balance;
    }

    public AccountStatus getStatus() {
        return status;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
