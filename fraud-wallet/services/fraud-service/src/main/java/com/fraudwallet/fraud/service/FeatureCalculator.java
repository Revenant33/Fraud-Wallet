package com.fraudwallet.fraud.service;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

import com.fraudwallet.fraud.domain.TransferHistory;
import com.fraudwallet.fraud.domain.TransferHistoryRepository;

/**
 * Computes the model's features for a transfer from the history, exactly as docs/ml/CONTRACT.md
 * defines them. The same definitions are implemented in Python (ml/reference_features.py), and
 * both must reproduce ml/tests/feature_vectors.json: FeatureCalculatorTest checks this one.
 *
 * Only transfers strictly BEFORE the transfer's own time count: a transfer is never part of its
 * own history, and neither is another transfer with the same timestamp.
 */
@Service
public class FeatureCalculator {

    /** The user's average covers their last 20 earlier transfers. */
    static final int AVERAGE_WINDOW = 20;

    private final TransferHistoryRepository history;

    public FeatureCalculator(TransferHistoryRepository history) {
        this.history = history;
    }

    public Features compute(TransferHistory transfer) {
        Instant t = transfer.getOccurredAt();
        Instant oneHourAgo = t.minus(Duration.ofHours(1));
        Instant dayAgo = t.minus(Duration.ofHours(24));

        BigDecimal amountVsAverage = amountVsUserAverage(transfer);
        long inLastHour = history.countByFromAccountIdAndOccurredAtGreaterThanEqualAndOccurredAtLessThan(
                transfer.getFromAccountId(), oneHourAgo, t);
        long inLastDay = history.countByFromAccountIdAndOccurredAtGreaterThanEqualAndOccurredAtLessThan(
                transfer.getFromAccountId(), dayAgo, t);
        BigDecimal sumLastDay = history.sumSent(transfer.getFromAccountId(), dayAgo, t).setScale(2, RoundingMode.HALF_UP);
        boolean knownRecipient = history.existsByFromAccountIdAndToAccountIdAndOccurredAtLessThan(
                transfer.getFromAccountId(), transfer.getToAccountId(), t);
        boolean hasHistory = history.existsByFromAccountIdAndOccurredAtLessThan(transfer.getFromAccountId(), t);
        long inbound = history.countDistinctSenders(transfer.getToAccountId(), dayAgo, t);

        return new Features(
                transfer.getAmount(),
                amountVsAverage,
                inLastHour,
                inLastDay,
                sumLastDay,
                knownRecipient ? 0 : 1,
                hasHistory ? 0 : 1,
                t.atOffset(ZoneOffset.UTC).getHour(),
                inbound);
    }

    /** The amount divided by the average of the sender's last 20 earlier transfers; 1.0 if there is none. */
    private BigDecimal amountVsUserAverage(TransferHistory transfer) {
        List<BigDecimal> earlier = history.findEarlierAmounts(
                transfer.getFromAccountId(), transfer.getOccurredAt(), PageRequest.of(0, AVERAGE_WINDOW));
        if (earlier.isEmpty()) {
            return new BigDecimal("1.0000");
        }
        BigDecimal total = earlier.stream().reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal average = total.divide(BigDecimal.valueOf(earlier.size()), MathContext.DECIMAL64);
        if (average.signum() == 0) {
            return new BigDecimal("1.0000");
        }
        return transfer.getAmount().divide(average, 4, RoundingMode.HALF_UP);
    }
}
