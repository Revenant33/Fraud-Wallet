package com.fraudwallet.fraud.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.fraudwallet.fraud.client.ModelClient;
import com.fraudwallet.fraud.domain.CaseSource;
import com.fraudwallet.fraud.domain.CaseStatus;
import com.fraudwallet.fraud.domain.FraudCase;
import com.fraudwallet.fraud.domain.FraudCaseRepository;
import com.fraudwallet.fraud.domain.TransferScoreRepository;

/**
 * Numbers for the analyst dashboard, computed from what is stored: the cases and the scores.
 *
 * Two things are kept apart on purpose:
 *  - DETECTION: who raised a case (the rules or the model) and what score the model gave.
 *  - DECISIONS: what analysts did with the cases. "Dismissed" and "confirmed fraud" are an analyst's
 *    judgement, not verified ground truth, so nothing here calls a dismissed case a "false positive".
 *
 * A "period" is the last N days in UTC, today included. Cases are counted by the day they were CREATED,
 * and each case is counted once. Rule cases have no score and are left out of every score figure.
 */
@Service
public class AnalyticsService {

    public static final int MAX_DAYS = 365;
    private static final int BUCKETS = 10;

    /** One day of new cases. */
    public record Day(LocalDate date, long rules, long model) {
    }

    /** One bar of the score histogram: scores in [from, to) (the last bar includes 1.0). */
    public record Bucket(double from, double to, long count) {
    }

    public record Period(LocalDate from, LocalDate to, int days) {
    }

    public record Cases(long total, long open, long dismissed, long confirmedFraud, long rules, long model) {
    }

    public record AnalystDecisions(UUID analystId, long dismissed, long confirmedFraud) {
    }

    public record Decisions(long decided, long dismissed, long confirmedFraud, Double confirmedShare,
                            Double averageMinutesToDecision, List<AnalystDecisions> byAnalyst) {
    }

    public record ModelCases(long scoredCases, BigDecimal averageScore, long highRiskCases,
                             BigDecimal highRiskThreshold, BigDecimal caseThreshold) {
    }

    public record Scoring(long transfersScored, long flaggedAtCaseThreshold, List<Bucket> histogram) {
    }

    public record Report(Period period, Cases cases, Decisions decisions, ModelCases model, Scoring scoring,
                         List<Day> daily, String note) {
    }

    private final FraudCaseRepository cases;
    private final TransferScoreRepository scores;
    private final ModelClient model;
    private final Clock clock;
    private final BigDecimal highRiskThreshold;
    private final BigDecimal caseThreshold;

    public AnalyticsService(FraudCaseRepository cases, TransferScoreRepository scores, ModelClient model, Clock clock,
                            @Value("${fraud.analytics.high-risk-threshold:0.95}") BigDecimal highRiskThreshold,
                            @Value("${fraud.scoring.case-threshold:0.80}") BigDecimal caseThreshold) {
        this.cases = cases;
        this.scores = scores;
        this.model = model;
        this.clock = clock;
        this.highRiskThreshold = highRiskThreshold;
        this.caseThreshold = caseThreshold;
    }

    @Transactional(readOnly = true)
    public Report report(int days) {
        if (days < 1 || days > MAX_DAYS) {
            throw new IllegalArgumentException("days must be between 1 and " + MAX_DAYS);
        }
        LocalDate today = LocalDate.ofInstant(clock.instant(), ZoneOffset.UTC);
        LocalDate firstDay = today.minusDays(days - 1L);
        Instant from = firstDay.atStartOfDay(ZoneOffset.UTC).toInstant();
        Instant to = today.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant();

        List<FraudCase> inPeriod = cases.findByCreatedAtGreaterThanEqualAndCreatedAtLessThan(from, to);

        return new Report(
                new Period(firstDay, today, days),
                countCases(inPeriod),
                decisions(inPeriod),
                modelCases(inPeriod),
                scoring(from, to),
                daily(inPeriod, firstDay, today),
                "Dismissed and confirmed fraud are analyst decisions, not verified labels. "
                        + "Score figures use only the cases the model opened or the transfers it scored.");
    }

    /** What the model is and how it did in offline evaluation (fetched from model-service). */
    public ModelClient.ModelInfo modelInfo() {
        return model.info();
    }

    private static Cases countCases(List<FraudCase> list) {
        return new Cases(list.size(),
                count(list, c -> c.getStatus() == CaseStatus.OPEN),
                count(list, c -> c.getStatus() == CaseStatus.DISMISSED),
                count(list, c -> c.getStatus() == CaseStatus.CONFIRMED_FRAUD),
                count(list, c -> c.getSource() == CaseSource.RULES),
                count(list, c -> c.getSource() == CaseSource.MODEL));
    }

    private static Decisions decisions(List<FraudCase> list) {
        List<FraudCase> decided = list.stream().filter(c -> c.getStatus() != CaseStatus.OPEN).toList();
        long dismissed = count(decided, c -> c.getStatus() == CaseStatus.DISMISSED);
        long confirmed = decided.size() - dismissed;

        Double share = decided.isEmpty() ? null : round4((double) confirmed / decided.size());

        List<Duration> waits = decided.stream()
                .filter(c -> c.getDecidedAt() != null)
                .map(c -> Duration.between(c.getCreatedAt(), c.getDecidedAt()))
                .toList();
        Double averageMinutes = waits.isEmpty() ? null
                : round4(waits.stream().mapToLong(Duration::toSeconds).average().orElse(0) / 60.0);

        Map<UUID, long[]> perAnalyst = new LinkedHashMap<>();
        for (FraudCase c : decided) {
            if (c.getDecidedBy() == null) {
                continue;
            }
            long[] counts = perAnalyst.computeIfAbsent(c.getDecidedBy(), id -> new long[2]);
            counts[c.getStatus() == CaseStatus.DISMISSED ? 0 : 1]++;
        }
        List<AnalystDecisions> byAnalyst = new ArrayList<>();
        perAnalyst.forEach((id, counts) -> byAnalyst.add(new AnalystDecisions(id, counts[0], counts[1])));
        byAnalyst.sort(Comparator.comparingLong((AnalystDecisions a) -> a.dismissed() + a.confirmedFraud()).reversed());

        return new Decisions(decided.size(), dismissed, confirmed, share, averageMinutes, byAnalyst);
    }

    private ModelCases modelCases(List<FraudCase> list) {
        List<BigDecimal> withScore = list.stream()
                .filter(c -> c.getSource() == CaseSource.MODEL && c.getScore() != null)
                .map(FraudCase::getScore).toList();
        BigDecimal average = withScore.isEmpty() ? null
                : withScore.stream().reduce(BigDecimal.ZERO, BigDecimal::add)
                        .divide(BigDecimal.valueOf(withScore.size()), 4, RoundingMode.HALF_UP);
        long highRisk = withScore.stream().filter(s -> s.compareTo(highRiskThreshold) >= 0).count();
        return new ModelCases(withScore.size(), average, highRisk, highRiskThreshold, caseThreshold);
    }

    private Scoring scoring(Instant from, Instant to) {
        List<BigDecimal> all = scores.scoresBetween(from, to);
        long[] counts = new long[BUCKETS];
        for (BigDecimal score : all) {
            counts[Math.min(BUCKETS - 1, score.multiply(BigDecimal.TEN).intValue())]++;
        }
        List<Bucket> histogram = new ArrayList<>();
        for (int i = 0; i < BUCKETS; i++) {
            histogram.add(new Bucket(i / 10.0, (i + 1) / 10.0, counts[i]));
        }
        long flagged = all.stream().filter(s -> s.compareTo(caseThreshold) >= 0).count();
        return new Scoring(all.size(), flagged, histogram);
    }

    /** One entry per day of the period, including days without cases (so a chart has no gaps). */
    private static List<Day> daily(List<FraudCase> list, LocalDate firstDay, LocalDate lastDay) {
        Map<LocalDate, long[]> perDay = new LinkedHashMap<>();
        for (LocalDate d = firstDay; !d.isAfter(lastDay); d = d.plusDays(1)) {
            perDay.put(d, new long[2]);
        }
        for (FraudCase c : list) {
            long[] counts = perDay.get(LocalDate.ofInstant(c.getCreatedAt(), ZoneOffset.UTC));
            if (counts != null) {
                counts[c.getSource() == CaseSource.RULES ? 0 : 1]++;
            }
        }
        List<Day> days = new ArrayList<>();
        perDay.forEach((date, counts) -> days.add(new Day(date, counts[0], counts[1])));
        return days;
    }

    private static long count(List<FraudCase> list, java.util.function.Predicate<FraudCase> test) {
        return list.stream().filter(test).count();
    }

    private static double round4(double value) {
        return BigDecimal.valueOf(value).setScale(4, RoundingMode.HALF_UP).doubleValue();
    }
}
