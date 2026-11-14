package com.fraudwallet.account.domain;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import org.springframework.data.domain.Persistable;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;

/**
 * The record of one successful debit or credit. Its id is the {@code operationId} chosen by
 * the caller: that is the idempotency key. If the same id arrives again, we find this row and
 * answer with it instead of moving money a second time.
 *
 * Rows are written once and never changed.
 */
@Entity
@Table(name = "account_operations")
public class AccountOperation implements Persistable<UUID> {

    @Id
    @Column(name = "operation_id")
    private UUID operationId;

    @Column(name = "account_id", nullable = false, updatable = false)
    private UUID accountId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false, length = 8)
    private OperationType type;

    @Column(nullable = false, updatable = false, precision = 19, scale = 2)
    private BigDecimal amount;

    @Column(name = "balance_after", nullable = false, updatable = false, precision = 19, scale = 2)
    private BigDecimal balanceAfter;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    /**
     * The id is assigned by the caller, so Spring Data cannot tell "new" from "existing" by
     * looking at it. Without this flag, save() would run an extra SELECT and, worse, could
     * silently overwrite an existing row. With it, save() always INSERTs.
     */
    @Transient
    private boolean newEntity = true;

    /** Required by JPA. */
    protected AccountOperation() {
    }

    private AccountOperation(UUID operationId, UUID accountId, OperationType type,
                             BigDecimal amount, BigDecimal balanceAfter, Instant createdAt) {
        this.operationId = operationId;
        this.accountId = accountId;
        this.type = type;
        this.amount = amount;
        this.balanceAfter = balanceAfter;
        this.createdAt = createdAt;
    }

    public static AccountOperation record(UUID operationId, UUID accountId, OperationType type,
                                          BigDecimal amount, BigDecimal balanceAfter, Instant now) {
        return new AccountOperation(operationId, accountId, type, amount, balanceAfter, now);
    }

    /**
     * Is this the very same request as the one recorded here? Amounts are compared by value
     * (10.0 equals 10.00), not by number of decimals.
     */
    public boolean isSameRequest(UUID otherAccountId, OperationType otherType, BigDecimal otherAmount) {
        return accountId.equals(otherAccountId)
                && type == otherType
                && amount.compareTo(otherAmount) == 0;
    }

    @Override
    public UUID getId() {
        return operationId;
    }

    @Override
    public boolean isNew() {
        return newEntity;
    }

    @PrePersist
    @PostLoad
    void markNotNew() {
        this.newEntity = false;
    }

    public UUID getOperationId() {
        return operationId;
    }

    public UUID getAccountId() {
        return accountId;
    }

    public OperationType getType() {
        return type;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public BigDecimal getBalanceAfter() {
        return balanceAfter;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
