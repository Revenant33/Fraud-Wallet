package com.fraudwallet.fraud.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.fraudwallet.fraud.config.RulesProperties;
import com.fraudwallet.fraud.domain.Decision;
import com.fraudwallet.fraud.domain.RuleHit;
import com.fraudwallet.fraud.domain.TransferHistoryRepository;

/** The rules on their own: a fake history and a frozen clock, no database. */
class RuleEngineTest {

    private static final Instant NOW = Instant.parse("2026-12-24T12:00:00Z");

    private final TransferHistoryRepository history = mock(TransferHistoryRepository.class);
    private final Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
    private final UUID from = UUID.randomUUID();
    private final UUID to = UUID.randomUUID();

    private RuleEngine engine;

    private RulesProperties rules(Set<UUID> blocked) {
        // hold above 2000, block above 10000, 5 transfers in 10 minutes, new recipient above 500
        return new RulesProperties(new BigDecimal("2000.00"), new BigDecimal("10000.00"), 10, 5,
                new BigDecimal("500.00"), blocked);
    }

    @BeforeEach
    void setUp() {
        engine = new RuleEngine(history, rules(Set.of()), clock);
        // By default: a quiet sender who already knows this recipient.
        when(history.countByFromAccountIdAndOccurredAtGreaterThanEqual(eq(from), any())).thenReturn(0L);
        when(history.existsByFromAccountIdAndToAccountId(from, to)).thenReturn(true);
    }

    private static BigDecimal money(String value) {
        return new BigDecimal(value);
    }

    private static java.util.List<String> codes(RuleEngine.Result result) {
        return result.hits().stream().map(RuleHit::code).toList();
    }

    @Test
    void anOrdinaryTransfer_isAllowed_withNoRuleFired() {
        RuleEngine.Result result = engine.evaluate(from, to, money("100.00"));

        assertThat(result.decision()).isEqualTo(Decision.ALLOW);
        assertThat(result.hits()).isEmpty();
    }

    @Test
    void anAmountAboveTheHoldLimit_isHeld() {
        RuleEngine.Result result = engine.evaluate(from, to, money("2000.01"));

        assertThat(result.decision()).isEqualTo(Decision.HOLD);
        assertThat(codes(result)).containsExactly(RuleEngine.AMOUNT_OVER_HOLD_LIMIT);
    }

    @Test
    void anAmountExactlyAtTheHoldLimit_isAllowed() {
        assertThat(engine.evaluate(from, to, money("2000.00")).decision()).isEqualTo(Decision.ALLOW);
    }

    @Test
    void anAmountAboveTheBlockLimit_isBlocked_andOnlyTheBlockRuleIsReported() {
        RuleEngine.Result result = engine.evaluate(from, to, money("10000.01"));

        assertThat(result.decision()).isEqualTo(Decision.BLOCK);
        assertThat(codes(result)).containsExactly(RuleEngine.AMOUNT_OVER_BLOCK_LIMIT);
    }

    @Test
    void aBlockedAccount_blocksTheTransfer_whetherItSendsOrReceives() {
        RuleEngine blockSender = new RuleEngine(history, rules(Set.of(from)), clock);
        RuleEngine blockRecipient = new RuleEngine(history, rules(Set.of(to)), clock);

        assertThat(blockSender.evaluate(from, to, money("10.00")).decision()).isEqualTo(Decision.BLOCK);
        assertThat(blockRecipient.evaluate(from, to, money("10.00")).decision()).isEqualTo(Decision.BLOCK);
        assertThat(codes(blockSender.evaluate(from, to, money("10.00")))).containsExactly(RuleEngine.BLOCKED_ACCOUNT);
    }

    @Test
    void tooManyRecentTransfers_isHeld() {
        when(history.countByFromAccountIdAndOccurredAtGreaterThanEqual(eq(from), any())).thenReturn(5L);

        RuleEngine.Result result = engine.evaluate(from, to, money("10.00"));

        assertThat(result.decision()).isEqualTo(Decision.HOLD);
        assertThat(codes(result)).containsExactly(RuleEngine.VELOCITY);
    }

    @Test
    void justUnderTheVelocityLimit_isAllowed() {
        when(history.countByFromAccountIdAndOccurredAtGreaterThanEqual(eq(from), any())).thenReturn(4L);

        assertThat(engine.evaluate(from, to, money("10.00")).decision()).isEqualTo(Decision.ALLOW);
    }

    @Test
    void theVelocityWindowStartsTenMinutesAgo() {
        engine.evaluate(from, to, money("10.00"));

        org.mockito.Mockito.verify(history)
                .countByFromAccountIdAndOccurredAtGreaterThanEqual(from, NOW.minusSeconds(600));
    }

    @Test
    void aLargeFirstTransferToANewRecipient_isHeld() {
        when(history.existsByFromAccountIdAndToAccountId(from, to)).thenReturn(false);

        RuleEngine.Result result = engine.evaluate(from, to, money("600.00"));

        assertThat(result.decision()).isEqualTo(Decision.HOLD);
        assertThat(codes(result)).containsExactly(RuleEngine.LARGE_TRANSFER_TO_NEW_RECIPIENT);
    }

    @Test
    void aSmallFirstTransferToANewRecipient_isAllowed() {
        when(history.existsByFromAccountIdAndToAccountId(from, to)).thenReturn(false);

        assertThat(engine.evaluate(from, to, money("500.00")).decision()).isEqualTo(Decision.ALLOW);
    }

    @Test
    void severalRulesCanFire_andTheWorstDecisionWins() {
        when(history.countByFromAccountIdAndOccurredAtGreaterThanEqual(eq(from), any())).thenReturn(9L);
        when(history.existsByFromAccountIdAndToAccountId(from, to)).thenReturn(false);

        RuleEngine.Result held = engine.evaluate(from, to, money("2500.00"));
        assertThat(held.decision()).isEqualTo(Decision.HOLD);
        assertThat(codes(held)).containsExactlyInAnyOrder(RuleEngine.AMOUNT_OVER_HOLD_LIMIT, RuleEngine.VELOCITY,
                RuleEngine.LARGE_TRANSFER_TO_NEW_RECIPIENT);

        RuleEngine.Result blocked = engine.evaluate(from, to, money("20000.00"));
        assertThat(blocked.decision()).isEqualTo(Decision.BLOCK);
    }
}
