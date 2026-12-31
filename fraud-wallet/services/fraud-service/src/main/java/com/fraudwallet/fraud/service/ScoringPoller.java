package com.fraudwallet.fraud.service;

import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.fraudwallet.fraud.domain.TransferHistory;
import com.fraudwallet.fraud.domain.TransferHistoryRepository;
import com.fraudwallet.fraud.domain.TransferScore;

/**
 * Every few seconds, scores the completed transfers that have no score yet, oldest first.
 *
 * Whatever has no score yet is simply "waiting", so there is no separate queue and nothing can be
 * lost: if the model is down the transfers wait, and they are scored when it is back. If the model
 * cannot answer, the round stops (no point calling a service that is down, and order is kept).
 * A transfer that fails for another reason is logged and skipped, so it cannot block the others.
 */
@Component
public class ScoringPoller {

    private static final Logger log = LoggerFactory.getLogger(ScoringPoller.class);

    private final TransferHistoryRepository history;
    private final ScoringService scoring;
    private final AccountFreezer freezer;
    private final int batchSize;
    private final boolean enabled;

    public ScoringPoller(TransferHistoryRepository history, ScoringService scoring, AccountFreezer freezer,
                         @Value("${fraud.scoring.batch-size:20}") int batchSize,
                         @Value("${fraud.scoring.enabled:true}") boolean enabled) {
        this.history = history;
        this.scoring = scoring;
        this.freezer = freezer;
        this.batchSize = batchSize;
        this.enabled = enabled;
    }

    @Scheduled(fixedDelayString = "${fraud.scoring.poll-interval-ms:5000}",
            initialDelayString = "${fraud.scoring.poll-interval-ms:5000}")
    public void run() {
        if (!enabled) {
            return;
        }
        try {
            scorePending();
        } catch (RuntimeException e) {
            log.warn("Scoring round failed: {}", e.getMessage());
        }
    }

    /** One round. Returns how many transfers were scored. Public so tests can run a round on demand. */
    public int scorePending() {
        List<TransferHistory> waiting = history.findUnscored(PageRequest.of(0, batchSize));
        int scored = 0;
        for (TransferHistory transfer : waiting) {
            try {
                TransferScore result = scoring.score(transfer);
                scored++;
                // After the score is saved (outside its transaction): a very high score freezes the sender.
                freezer.onScored(transfer, result.getScore());
            } catch (ModelUnavailableException unavailable) {
                log.warn("model-service unavailable, {} transfer(s) wait for the next round: {}",
                        waiting.size() - scored, unavailable.getMessage());
                break;
            } catch (RuntimeException failure) {
                log.error("Could not score transfer {}: {}", transfer.getTransferId(), failure.toString());
            }
        }
        return scored;
    }
}
