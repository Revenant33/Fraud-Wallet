package com.fraudwallet.fraud.domain;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** The model's score for one completed transfer, with everything needed to explain it later. */
@Entity
@Table(name = "transfer_scores")
public class TransferScore {

    @Id
    @Column(name = "transfer_id")
    private UUID transferId;

    @Column(nullable = false, precision = 5, scale = 4)
    private BigDecimal score;

    @Column(name = "model_version", nullable = false, length = 64)
    private String modelVersion;

    @Column(nullable = false, columnDefinition = "TEXT")
    private String features;

    @Column(nullable = false, columnDefinition = "TEXT")
    private String reasons;

    @Column(name = "scored_at", nullable = false)
    private Instant scoredAt;

    protected TransferScore() {
        // for JPA
    }

    public TransferScore(UUID transferId, BigDecimal score, String modelVersion, String features, String reasons,
                         Instant scoredAt) {
        this.transferId = transferId;
        this.score = score;
        this.modelVersion = modelVersion;
        this.features = features;
        this.reasons = reasons;
        this.scoredAt = scoredAt;
    }

    public UUID getTransferId() {
        return transferId;
    }

    public BigDecimal getScore() {
        return score;
    }

    public String getModelVersion() {
        return modelVersion;
    }

    public String getFeatures() {
        return features;
    }

    public String getReasons() {
        return reasons;
    }

    public Instant getScoredAt() {
        return scoredAt;
    }
}
