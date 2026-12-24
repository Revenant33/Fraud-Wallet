package com.fraudwallet.transaction.domain;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** An event waiting to be delivered to fraud-service (outbox pattern). */
@Entity
@Table(name = "outbox_events")
public class OutboxEvent {

    public static final String TRANSFER_COMPLETED = "TRANSFER_COMPLETED";
    private static final int MAX_ERROR_LENGTH = 500;

    @Id
    private UUID id;

    @Column(name = "event_type", nullable = false, updatable = false, length = 64)
    private String eventType;

    @Column(name = "transfer_id", nullable = false, updatable = false)
    private UUID transferId;

    @Column(nullable = false, updatable = false, columnDefinition = "TEXT")
    private String payload;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "delivered_at")
    private Instant deliveredAt;

    @Column(nullable = false)
    private int attempts;

    @Column(name = "last_error", length = MAX_ERROR_LENGTH)
    private String lastError;

    protected OutboxEvent() {
        // for JPA
    }

    private OutboxEvent(UUID id, String eventType, UUID transferId, String payload, Instant now) {
        this.id = id;
        this.eventType = eventType;
        this.transferId = transferId;
        this.payload = payload;
        this.createdAt = now;
    }

    public static OutboxEvent transferCompleted(UUID transferId, String payloadJson, Instant now) {
        return new OutboxEvent(UUID.randomUUID(), TRANSFER_COMPLETED, transferId, payloadJson, now);
    }

    public void markDelivered(Instant now) {
        this.deliveredAt = now;
        this.lastError = null;
    }

    public void recordFailure(String error, Instant now) {
        this.attempts++;
        this.lastError = error == null ? null
                : error.length() > MAX_ERROR_LENGTH ? error.substring(0, MAX_ERROR_LENGTH) : error;
    }

    public UUID getId() {
        return id;
    }

    public String getEventType() {
        return eventType;
    }

    public UUID getTransferId() {
        return transferId;
    }

    public String getPayload() {
        return payload;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getDeliveredAt() {
        return deliveredAt;
    }

    public int getAttempts() {
        return attempts;
    }

    public String getLastError() {
        return lastError;
    }
}
