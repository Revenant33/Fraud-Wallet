package com.fraudwallet.transaction.client;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.fraudwallet.transaction.config.AccountClientConfig;
import com.fraudwallet.transaction.support.FakeFraudService;

import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;

/** The real HTTP client against a fake fraud-service: every way the check can answer or fail. */
class FraudClientTest {

    private static final FakeFraudService FRAUD = new FakeFraudService();
    private static final UUID FROM = UUID.randomUUID();
    private static final UUID TO = UUID.randomUUID();
    private static final BigDecimal AMOUNT = new BigDecimal("40.00");

    private CircuitBreaker breaker;
    private FraudClient client;

    @AfterAll
    static void stop() {
        FRAUD.close();
    }

    @BeforeEach
    void setUp() {
        FRAUD.reset();
        breaker = CircuitBreaker.of("test", CircuitBreakerConfig.custom()
                .slidingWindowSize(4).minimumNumberOfCalls(2).failureRateThreshold(50).build());
        client = new FraudClient(
                AccountClientConfig.buildRestClient(FRAUD.baseUrl(), 200, 300).mutate()
                        .defaultHeader("X-Internal-Auth", "the-secret").build(),
                breaker, true);
    }

    @Test
    void eachDecision_isReturned() {
        for (FraudVerdict verdict : FraudVerdict.values()) {
            FRAUD.answer(verdict.name());
            assertThat(client.check(FROM, TO, AMOUNT)).contains(verdict);
        }
    }

    @Test
    void theRequestCarriesTheTransferAndTheSecret() {
        client.check(FROM, TO, AMOUNT);

        FakeFraudService.Received request = FRAUD.received().get(0);
        assertThat(request.secretHeader()).isEqualTo("the-secret");
        assertThat(request.body()).contains(FROM.toString()).contains(TO.toString()).contains("40.00");
    }

    @Test
    void aSlowAnswer_isGivenUpOn_soTheTransferIsNotDelayed() {
        FRAUD.delay(1500);

        long start = System.nanoTime();
        Optional<FraudVerdict> verdict = client.check(FROM, TO, AMOUNT);
        long elapsedMs = (System.nanoTime() - start) / 1_000_000;

        assertThat(verdict).isEmpty();
        assertThat(elapsedMs).isLessThan(1000); // about 300 ms, far below the 1500 ms delay
    }

    @Test
    void anErrorFromFraudService_meansNoAnswer_notAnException() {
        FRAUD.answerWith(500, "{}");
        assertThat(client.check(FROM, TO, AMOUNT)).isEmpty();

        FRAUD.answerWith(401, "{}");
        assertThat(client.check(FROM, TO, AMOUNT)).isEmpty();
    }

    @Test
    void aGarbledAnswer_meansNoAnswer() {
        FRAUD.answerWith(200, "{\"decision\":\"MAYBE\"}");
        assertThat(client.check(FROM, TO, AMOUNT)).isEmpty();

        FRAUD.answerWith(200, "not json");
        assertThat(client.check(FROM, TO, AMOUNT)).isEmpty();
    }

    @Test
    void aServiceThatIsNotThere_meansNoAnswer() {
        FraudClient nobodyHome = new FraudClient(
                AccountClientConfig.buildRestClient("http://127.0.0.1:1", 200, 300), breaker, true);

        assertThat(nobodyHome.check(FROM, TO, AMOUNT)).isEmpty();
    }

    @Test
    void afterRepeatedFailures_theCircuitOpens_andFraudServiceIsNotCalledAnymore() {
        FRAUD.answerWith(500, "{}");
        client.check(FROM, TO, AMOUNT);
        client.check(FROM, TO, AMOUNT);
        assertThat(breaker.getState()).isEqualTo(CircuitBreaker.State.OPEN);
        int callsBefore = FRAUD.received().size();

        FRAUD.answer("ALLOW");
        assertThat(client.check(FROM, TO, AMOUNT)).isEmpty(); // refused locally, no waiting

        assertThat(FRAUD.received()).hasSize(callsBefore);
    }

    @Test
    void whenSwitchedOff_noCallIsMade() {
        FraudClient off = new FraudClient(
                AccountClientConfig.buildRestClient(FRAUD.baseUrl(), 200, 300), breaker, false);

        assertThat(off.check(FROM, TO, AMOUNT)).isEmpty();
        assertThat(FRAUD.received()).isEmpty();
    }
}
