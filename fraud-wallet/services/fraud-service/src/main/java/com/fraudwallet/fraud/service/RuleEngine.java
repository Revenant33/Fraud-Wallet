package com.fraudwallet.fraud.service;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.springframework.stereotype.Service;

import com.fraudwallet.fraud.config.RulesProperties;
import com.fraudwallet.fraud.domain.Decision;
import com.fraudwallet.fraud.domain.RuleHit;
import com.fraudwallet.fraud.domain.TransferHistoryRepository;

/**
 * The fast check that runs before a transfer. Rules only, no model, no network: it must answer in a
 * few milliseconds because the customer is waiting (ADR 0005).
 *
 * Every rule that fires is reported, and the final decision is the most severe one among them.
 * No rule fired means ALLOW.
 */
@Service
public class RuleEngine {

    public static final String BLOCKED_ACCOUNT = "BLOCKED_ACCOUNT";
    public static final String AMOUNT_OVER_BLOCK_LIMIT = "AMOUNT_OVER_BLOCK_LIMIT";
    public static final String AMOUNT_OVER_HOLD_LIMIT = "AMOUNT_OVER_HOLD_LIMIT";
    public static final String VELOCITY = "VELOCITY";
    public static final String LARGE_TRANSFER_TO_NEW_RECIPIENT = "LARGE_TRANSFER_TO_NEW_RECIPIENT";

    /** What the check returns. */
    public record Result(Decision decision, List<RuleHit> hits) {
    }

    private final TransferHistoryRepository history;
    private final RulesProperties rules;
    private final Clock clock;

    public RuleEngine(TransferHistoryRepository history, RulesProperties rules, Clock clock) {
        this.history = history;
        this.rules = rules;
        this.clock = clock;
    }

    public Result evaluate(UUID from, UUID to, BigDecimal amount) {
        List<RuleHit> hits = new ArrayList<>();

        if (rules.blockedAccounts().contains(from) || rules.blockedAccounts().contains(to)) {
            hits.add(new RuleHit(BLOCKED_ACCOUNT, Decision.BLOCK, "An account involved in this transfer is blocked."));
        }

        if (amount.compareTo(rules.blockAmount()) > 0) {
            hits.add(new RuleHit(AMOUNT_OVER_BLOCK_LIMIT, Decision.BLOCK,
                    "Amount is above the limit of " + rules.blockAmount() + "."));
        } else if (amount.compareTo(rules.holdAmount()) > 0) {
            hits.add(new RuleHit(AMOUNT_OVER_HOLD_LIMIT, Decision.HOLD,
                    "Amount is above " + rules.holdAmount() + ": needs a review."));
        }

        Instant since = clock.instant().minus(Duration.ofMinutes(rules.velocityWindowMinutes()));
        long recent = history.countByFromAccountIdAndOccurredAtGreaterThanEqual(from, since);
        if (recent >= rules.velocityMaxTransfers()) {
            hits.add(new RuleHit(VELOCITY, Decision.HOLD, "The sender already made " + recent
                    + " transfers in the last " + rules.velocityWindowMinutes() + " minutes."));
        }

        if (amount.compareTo(rules.newRecipientAmount()) > 0 && !history.existsByFromAccountIdAndToAccountId(from, to)) {
            hits.add(new RuleHit(LARGE_TRANSFER_TO_NEW_RECIPIENT, Decision.HOLD,
                    "First transfer to this recipient and the amount is above " + rules.newRecipientAmount() + "."));
        }

        Decision decision = hits.stream().map(RuleHit::decision).reduce(Decision.ALLOW, Decision::worst);
        return new Result(decision, List.copyOf(hits));
    }
}
