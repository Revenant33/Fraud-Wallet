package com.fraudwallet.fraud.web;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import com.fraudwallet.fraud.domain.CaseSource;
import com.fraudwallet.fraud.domain.CaseStatus;
import com.fraudwallet.fraud.domain.FraudCase;

public record CaseResponse(UUID id, UUID transferId, CaseSource source, CaseStatus status, BigDecimal score,
                           String summary, Instant createdAt, Instant decidedAt, UUID decidedBy,
                           String modelVersion) {

    /** {@code modelVersion} is the model that scored the transfer (null for cases opened by the rules). */
    public static CaseResponse from(FraudCase c, String modelVersion) {
        return new CaseResponse(c.getId(), c.getTransferId(), c.getSource(), c.getStatus(), c.getScore(),
                c.getSummary(), c.getCreatedAt(), c.getDecidedAt(), c.getDecidedBy(), modelVersion);
    }
}
