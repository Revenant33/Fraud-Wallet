package com.fraudwallet.fraud.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fraudwallet.fraud.client.ModelClient;
import com.fraudwallet.fraud.domain.FraudCase;
import com.fraudwallet.fraud.domain.FraudCaseRepository;
import com.fraudwallet.fraud.domain.TransferHistory;
import com.fraudwallet.fraud.domain.TransferScore;
import com.fraudwallet.fraud.domain.TransferScoreRepository;

/**
 * Scores one completed transfer with the model and, if the score is high, opens a case for an
 * analyst. The score and the case are saved in one database transaction, so a transfer is never
 * "scored but missing its case".
 *
 * The model is called first. If it fails, an exception is thrown, nothing is saved, and the
 * transfer simply stays unscored: the poller tries it again later, so the model being down never
 * affects transfers.
 */
@Service
public class ScoringService {

    private static final Logger log = LoggerFactory.getLogger(ScoringService.class);

    private final FeatureCalculator features;
    private final ModelClient model;
    private final TransferScoreRepository scores;
    private final FraudCaseRepository cases;
    private final ObjectMapper json;
    private final Clock clock;
    private final BigDecimal caseThreshold;

    public ScoringService(FeatureCalculator features, ModelClient model, TransferScoreRepository scores,
                          FraudCaseRepository cases, ObjectMapper json, Clock clock,
                          @Value("${fraud.scoring.case-threshold:0.80}") BigDecimal caseThreshold) {
        this.features = features;
        this.model = model;
        this.scores = scores;
        this.cases = cases;
        this.json = json;
        this.clock = clock;
        this.caseThreshold = caseThreshold;
    }

    /** Scores a transfer. Throws {@link ModelUnavailableException} (and saves nothing) if the model cannot answer. */
    @Transactional
    public TransferScore score(TransferHistory transfer) {
        if (scores.existsById(transfer.getTransferId())) {
            return scores.findById(transfer.getTransferId()).orElseThrow(); // already done: never score twice
        }
        Features input = features.compute(transfer);
        ModelClient.ScoreResponse answer = model.score(input);

        BigDecimal score = BigDecimal.valueOf(answer.score()).setScale(4, RoundingMode.HALF_UP);
        TransferScore saved = scores.save(new TransferScore(
                transfer.getTransferId(), score, answer.modelVersion(),
                toJson(input), toJson(answer.reasons()), clock.instant()));

        if (score.compareTo(caseThreshold) >= 0 && !cases.existsByTransferId(transfer.getTransferId())) {
            cases.save(FraudCase.fromModel(transfer.getTransferId(), score, summary(score, answer), clock.instant()));
            log.info("Case opened for transfer {} (score {})", transfer.getTransferId(), score);
        }
        return saved;
    }

    private static String summary(BigDecimal score, ModelClient.ScoreResponse answer) {
        String why = answer.reasons() == null || answer.reasons().isEmpty() ? "no reason given"
                : answer.reasons().stream().map(ModelClient.Reason::feature).collect(Collectors.joining(", "));
        return "Model " + answer.modelVersion() + " scored " + score + " (" + why + ")";
    }

    private String toJson(Object value) {
        try {
            return json.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Could not write JSON", e);
        }
    }
}
