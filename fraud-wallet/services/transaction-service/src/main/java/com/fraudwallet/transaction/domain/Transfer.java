package com.fraudwallet.transaction.domain;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

/**
 * One transfer of money between two accounts, and the memory of how far we got.
 *
 * Money lives in another service, so this record is what lets us resume after a crash or a
 * timeout: we know whether the debit happened and whether the credit happened. Every change of
 * state goes through a method here that refuses impossible moves (for example completing a
 * transfer that was never debited).
 */
@Entity
@Table(name = "transfers")
public class Transfer {

    private static final int MAX_ERROR_LENGTH = 500;

    /** Failure code of a transfer refused by the fraud check. */
    public static final String FRAUD_BLOCKED = "FRAUD_BLOCKED";

    /** Failure code of a held transfer that an analyst refused. */
    public static final String REJECTED_BY_ANALYST = "REJECTED_BY_ANALYST";

    @Id
    private UUID id;

    @Column(name = "idempotency_key", nullable = false, updatable = false, length = 64)
    private String idempotencyKey;

    @Column(name = "from_account_id", nullable = false, updatable = false)
    private UUID fromAccountId;

    @Column(name = "to_account_id", nullable = false, updatable = false)
    private UUID toAccountId;

    @Column(nullable = false, updatable = false, precision = 19, scale = 2)
    private BigDecimal amount;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private TransferStatus status;

    @Column(name = "failure_code", length = 64)
    private String failureCode;

    /** What the fast fraud check said. Null until the check has run. */
    @Enumerated(EnumType.STRING)
    @Column(name = "fraud_check", length = 16)
    private FraudCheck fraudCheck;

    @Column(name = "last_error", length = MAX_ERROR_LENGTH)
    private String lastError;

    @Column(nullable = false)
    private int attempts;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    /**
     * Optimistic lock. A wrapper type (Long, not long) on purpose: null means "never saved",
     * which is how Spring Data knows save() must INSERT rather than merge.
     */
    @Version
    private Long version;

    /** Required by JPA. */
    protected Transfer() {
    }

    private Transfer(UUID id, String idempotencyKey, UUID fromAccountId, UUID toAccountId,
                     BigDecimal amount, Instant now) {
        this.id = id;
        this.idempotencyKey = idempotencyKey;
        this.fromAccountId = fromAccountId;
        this.toAccountId = toAccountId;
        this.amount = amount;
        this.status = TransferStatus.PENDING;
        this.attempts = 0;
        this.createdAt = now;
        this.updatedAt = now;
    }

    public static Transfer create(UUID id, String idempotencyKey, UUID fromAccountId, UUID toAccountId,
                                  BigDecimal amount, Instant now) {
        if (idempotencyKey == null || idempotencyKey.isBlank() || idempotencyKey.length() > 64) {
            throw new InvalidTransferException("The idempotency key must be 1 to 64 characters.");
        }
        if (fromAccountId == null || toAccountId == null) {
            throw new InvalidTransferException("Both accounts are required.");
        }
        if (fromAccountId.equals(toAccountId)) {
            throw new InvalidTransferException("The source and destination accounts must differ.");
        }
        if (amount == null || amount.signum() <= 0) {
            throw new InvalidTransferException("The amount must be greater than zero.");
        }
        if (amount.stripTrailingZeros().scale() > 2) {
            throw new InvalidTransferException("The amount cannot have more than 2 decimals.");
        }
        return new Transfer(id, idempotencyKey, fromAccountId, toAccountId, amount.setScale(2), now);
    }

    /** Is this the very same request as the one stored? Amounts are compared by value. */
    public boolean isSameRequest(UUID otherFrom, UUID otherTo, BigDecimal otherAmount) {
        return fromAccountId.equals(otherFrom)
                && toAccountId.equals(otherTo)
                && amount.compareTo(otherAmount) == 0;
    }

    // ---- state changes -------------------------------------------------------------------

    /** The money left the source account. */
    public void markDebited(Instant now) {
        requireStatus(TransferStatus.PENDING, "debited");
        moveTo(TransferStatus.DEBITED, now);
    }

    /** The money arrived. Final. */
    public void markCompleted(Instant now) {
        requireStatus(TransferStatus.DEBITED, "completed");
        moveTo(TransferStatus.COMPLETED, now);
    }

    /** The source account refused the debit, nothing moved. Final. */
    public void markFailed(String code, Instant now) {
        requireStatus(TransferStatus.PENDING, "failed");
        this.failureCode = code;
        moveTo(TransferStatus.FAILED, now);
    }

    /** The destination refused the credit for good: the debit must be given back. */
    public void markRefunding(String code, Instant now) {
        requireStatus(TransferStatus.DEBITED, "refunding");
        this.failureCode = code;
        moveTo(TransferStatus.REFUNDING, now);
    }

    /** The debit was given back. Final, and the failure code from the credit is kept. */
    public void markRefunded(Instant now) {
        requireStatus(TransferStatus.REFUNDING, "refunded");
        moveTo(TransferStatus.FAILED, now);
    }

    /**
     * The fast fraud check ran and the transfer may go ahead (ALLOW), or the check could not be
     * done (UNCHECKED). Remembered, so a resumed transfer is not checked a second time.
     */
    public void recordFraudCheck(FraudCheck result, Instant now) {
        requireStatus(TransferStatus.PENDING, "checked");
        if (result != FraudCheck.ALLOW && result != FraudCheck.UNCHECKED) {
            throw new IllegalArgumentException("Use markUnderReview or markBlockedByFraud for " + result);
        }
        if (this.fraudCheck != null) {
            throw new IllegalStateException("Transfer was already checked: " + fraudCheck);
        }
        this.fraudCheck = result;
        this.updatedAt = now;
    }

    /** The fraud check wants a human to look at it. No money has moved. */
    public void markUnderReview(Instant now) {
        requireStatus(TransferStatus.PENDING, "put under review");
        this.fraudCheck = FraudCheck.HOLD;
        moveTo(TransferStatus.UNDER_REVIEW, now);
    }

    /** The fraud check refused the transfer. No money has moved. Final. */
    public void markBlockedByFraud(Instant now) {
        requireStatus(TransferStatus.PENDING, "blocked");
        this.fraudCheck = FraudCheck.BLOCK;
        this.failureCode = FRAUD_BLOCKED;
        moveTo(TransferStatus.FAILED, now);
    }

    /**
     * An analyst approved the held transfer: it goes back to PENDING, marked RELEASED so the fast
     * check is not run again, and then continues with the debit like any other transfer.
     */
    public void release(Instant now) {
        requireStatus(TransferStatus.UNDER_REVIEW, "released");
        this.fraudCheck = FraudCheck.RELEASED;
        moveTo(TransferStatus.PENDING, now);
    }

    /** An analyst refused the held transfer. No money has moved. Final. */
    public void rejectByAnalyst(Instant now) {
        requireStatus(TransferStatus.UNDER_REVIEW, "rejected");
        this.failureCode = REJECTED_BY_ANALYST;
        moveTo(TransferStatus.FAILED, now);
    }

    /**
     * Something technical went wrong (timeout, service down). The state does not change, so
     * the transfer can be resumed later; we only note what happened.
     */
    public void recordAttemptFailure(String error, Instant now) {
        this.attempts++;
        this.lastError = error == null ? null
                : error.length() > MAX_ERROR_LENGTH ? error.substring(0, MAX_ERROR_LENGTH) : error;
        this.updatedAt = now;
    }

    private void requireStatus(TransferStatus expected, String action) {
        if (status != expected) {
            throw new IllegalStateException(
                    "Transfer cannot be " + action + " from status " + status + " (expected " + expected + ")");
        }
    }

    private void moveTo(TransferStatus next, Instant now) {
        this.status = next;
        this.lastError = null;
        this.updatedAt = now;
    }

    // ---- getters -------------------------------------------------------------------------

    public UUID getId() {
        return id;
    }

    public String getIdempotencyKey() {
        return idempotencyKey;
    }

    public UUID getFromAccountId() {
        return fromAccountId;
    }

    public UUID getToAccountId() {
        return toAccountId;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public TransferStatus getStatus() {
        return status;
    }

    public FraudCheck getFraudCheck() {
        return fraudCheck;
    }

    public String getFailureCode() {
        return failureCode;
    }

    public String getLastError() {
        return lastError;
    }

    public int getAttempts() {
        return attempts;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
