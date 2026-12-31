package com.fraudwallet.fraud.domain;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** A transfer an analyst has to look at. */
@Entity
@Table(name = "fraud_cases")
public class FraudCase {

    @Id
    private UUID id;

    @Column(name = "transfer_id", nullable = false, updatable = false)
    private UUID transferId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false, length = 16)
    private CaseSource source;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private CaseStatus status;

    @Column(precision = 5, scale = 4)
    private BigDecimal score;

    @Column(nullable = false, length = 500)
    private String summary;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "decided_at")
    private Instant decidedAt;

    @Column(name = "decided_by")
    private UUID decidedBy;

    protected FraudCase() {
        // for JPA
    }

    private FraudCase(UUID id, UUID transferId, CaseSource source, BigDecimal score, String summary, Instant now) {
        this.id = id;
        this.transferId = transferId;
        this.source = source;
        this.status = CaseStatus.OPEN;
        this.score = score;
        this.summary = summary.length() > 500 ? summary.substring(0, 500) : summary;
        this.createdAt = now;
    }

    public static FraudCase fromModel(UUID transferId, BigDecimal score, String summary, Instant now) {
        return new FraudCase(UUID.randomUUID(), transferId, CaseSource.MODEL, score, summary, now);
    }

    /** A transfer the rules held before it moved. It has no score. */
    public static FraudCase fromRules(UUID transferId, String summary, Instant now) {
        return new FraudCase(UUID.randomUUID(), transferId, CaseSource.RULES, null, summary, now);
    }

    public UUID getId() {
        return id;
    }

    public UUID getTransferId() {
        return transferId;
    }

    public CaseSource getSource() {
        return source;
    }

    public CaseStatus getStatus() {
        return status;
    }

    public BigDecimal getScore() {
        return score;
    }

    public String getSummary() {
        return summary;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getDecidedAt() {
        return decidedAt;
    }

    public UUID getDecidedBy() {
        return decidedBy;
    }
}
