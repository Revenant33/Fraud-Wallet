package com.fraudwallet.transaction.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.fraudwallet.transaction.config.AccountClientConfig;
import com.fraudwallet.transaction.support.FakeAccountService;
import com.fraudwallet.transaction.support.FakeAccountService.FakeResponse;

import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreaker.State;

/**
 * The HTTP client against a fake account-service that really listens on a port. No Spring, no
 * database, no Docker. Timeouts, retries and the circuit breaker are the real ones, with small
 * values so the tests stay fast.
 */
class AccountClientTest {

    private static final BigDecimal AMOUNT = new BigDecimal("30.00");

    private static FakeAccountService fake;

    private CircuitBreaker breaker;
    private AccountClient client;

    @BeforeAll
    static void startFake() {
        fake = new FakeAccountService();
    }

    @AfterAll
    static void stopFake() {
        fake.close();
    }

    @BeforeEach
    void setUp() {
        fake.reset();
        // window of 4 calls, judged once 4 calls were made, open at 50% failures, stays open "forever"
        // (the tests move to half-open by hand).
        breaker = AccountClientConfig.buildCircuitBreaker(4, 4, 50f, 60_000);
        client = new AccountClient(
                AccountClientConfig.buildRestClient(fake.baseUrl(), 500, 300),
                breaker,
                AccountClientConfig.buildRetry(3, 10));
    }

    @Test
    void success_returnsTheResult_afterOneCall() {
        UUID accountId = UUID.randomUUID();
        UUID operationId = UUID.randomUUID();

        OperationResult result = client.debit(accountId, operationId, AMOUNT);

        assertThat(result.operationId()).isEqualTo(operationId);
        assertThat(result.replayed()).isFalse();
        assertThat(fake.calls()).hasSize(1);
        assertThat(fake.calls().get(0).path()).isEqualTo("/internal/accounts/" + accountId + "/debit");
        assertThat(fake.calls().get(0).operationId()).isEqualTo(operationId.toString());
    }

    @Test
    void credit_usesTheCreditEndpoint() {
        UUID accountId = UUID.randomUUID();

        client.credit(accountId, UUID.randomUUID(), AMOUNT);

        assertThat(fake.calls().get(0).path()).isEqualTo("/internal/accounts/" + accountId + "/credit");
    }

    @Test
    void aBusinessRefusal_isReportedWithItsCode_andNeverRetried() {
        fake.alwaysAnswer(FakeResponse.rejected(409, "INSUFFICIENT_FUNDS"));

        assertThatThrownBy(() -> client.debit(UUID.randomUUID(), UUID.randomUUID(), AMOUNT))
                .isInstanceOfSatisfying(AccountRejectedException.class,
                        e -> assertThat(e.getCode()).isEqualTo("INSUFFICIENT_FUNDS"));

        assertThat(fake.calls()).hasSize(1);
    }

    @Test
    void anUnknownAccount_isARefusal_notAnOutage() {
        fake.alwaysAnswer(FakeResponse.status(404, "{}"));
        // A patient client: on a busy machine the first answer can exceed 300 ms, and a timeout would be retried.
        AccountClient patient = new AccountClient(
                AccountClientConfig.buildRestClient(fake.baseUrl(), 1000, 3000), breaker,
                AccountClientConfig.buildRetry(3, 10));

        assertThatThrownBy(() -> patient.credit(UUID.randomUUID(), UUID.randomUUID(), AMOUNT))
                .isInstanceOfSatisfying(AccountRejectedException.class,
                        e -> assertThat(e.getCode()).isEqualTo("ACCOUNT_NOT_FOUND"));

        assertThat(fake.calls()).hasSize(1);
    }

    @Test
    void aRefusalWithAnUnreadableBody_stillIsARefusal() {
        fake.alwaysAnswer(FakeResponse.status(409, "not json at all"));

        assertThatThrownBy(() -> client.debit(UUID.randomUUID(), UUID.randomUUID(), AMOUNT))
                .isInstanceOfSatisfying(AccountRejectedException.class,
                        e -> assertThat(e.getCode()).isEqualTo("REQUEST_REJECTED"));
    }

    @Test
    void aServerError_isRetriedThreeTimes_thenReportedAsUnavailable() {
        fake.alwaysAnswer(FakeResponse.unavailable());

        assertThatThrownBy(() -> client.debit(UUID.randomUUID(), UUID.randomUUID(), AMOUNT))
                .isInstanceOf(AccountServiceUnavailableException.class);

        assertThat(fake.calls()).hasSize(3);
    }

    @Test
    void tooManyRequests_isTreatedAsTemporary() {
        fake.alwaysAnswer(FakeResponse.status(429, "{}"));

        assertThatThrownBy(() -> client.debit(UUID.randomUUID(), UUID.randomUUID(), AMOUNT))
                .isInstanceOf(AccountServiceUnavailableException.class);

        assertThat(fake.calls()).hasSize(3);
    }

    @Test
    void aBriefGlitch_isAbsorbedByTheRetry() {
        AtomicInteger seen = new AtomicInteger();
        fake.behave(call -> seen.incrementAndGet() <= 2 ? FakeResponse.unavailable() : FakeResponse.success());
        UUID operationId = UUID.randomUUID();

        OperationResult result = client.debit(UUID.randomUUID(), operationId, AMOUNT);

        assertThat(result.operationId()).isEqualTo(operationId);
        assertThat(fake.calls()).hasSize(3);
        // Every attempt carried the same operation id: that is what makes retrying safe.
        assertThat(fake.calls()).extracting(FakeAccountService.RecordedCall::operationId)
                .containsOnly(operationId.toString());
    }

    @Test
    void aSlowAnswer_timesOut_insteadOfWaitingForever() {
        fake.alwaysAnswer(FakeResponse.success().after(1_000)); // the client gives up after 300 ms

        assertThatThrownBy(() -> client.debit(UUID.randomUUID(), UUID.randomUUID(), AMOUNT))
                .isInstanceOf(AccountServiceUnavailableException.class);

        assertThat(fake.calls()).hasSize(3);
    }

    @Test
    void aServiceThatIsNotListening_isReportedAsUnavailable() {
        int deadPort;
        try (FakeAccountService stopped = new FakeAccountService()) {
            deadPort = stopped.port();
        }
        AccountClient lonely = new AccountClient(
                AccountClientConfig.buildRestClient("http://127.0.0.1:" + deadPort, 500, 300),
                breaker,
                AccountClientConfig.buildRetry(2, 10));

        assertThatThrownBy(() -> lonely.debit(UUID.randomUUID(), UUID.randomUUID(), AMOUNT))
                .isInstanceOf(AccountServiceUnavailableException.class);
    }

    @Test
    void repeatedFailures_openTheBreaker_andLaterCallsFailFastWithoutTouchingTheNetwork() {
        fake.alwaysAnswer(FakeResponse.unavailable());

        // 1st call: 3 failed attempts. The breaker waits for 4 calls before judging.
        assertThatThrownBy(this::someDebit).isInstanceOf(AccountServiceUnavailableException.class);
        assertThat(fake.calls()).hasSize(3);
        assertThat(breaker.getState()).isEqualTo(State.CLOSED);

        // 2nd call: its first attempt is the 4th failure, the breaker opens, the next attempt is refused.
        assertThatThrownBy(this::someDebit).isInstanceOf(AccountServiceUnavailableException.class);
        assertThat(fake.calls()).hasSize(4);
        assertThat(breaker.getState()).isEqualTo(State.OPEN);

        // 3rd call: fails immediately, the fake is not contacted at all.
        assertThatThrownBy(this::someDebit)
                .isInstanceOf(AccountServiceUnavailableException.class)
                .hasMessageContaining("Circuit breaker");
        assertThat(fake.calls()).hasSize(4);
    }

    @Test
    void refusals_proveTheServiceIsAlive_soTheyNeverOpenTheBreaker() {
        fake.alwaysAnswer(FakeResponse.rejected(409, "INSUFFICIENT_FUNDS"));

        for (int i = 0; i < 8; i++) {
            assertThatThrownBy(this::someDebit).isInstanceOf(AccountRejectedException.class);
        }

        assertThat(breaker.getState()).isEqualTo(State.CLOSED);
        assertThat(fake.calls()).hasSize(8);
    }

    @Test
    void afterAnOutage_theBreakerLetsTrialCallsThrough_andClosesAgainOnSuccess() {
        fake.alwaysAnswer(FakeResponse.unavailable());
        assertThatThrownBy(this::someDebit).isInstanceOf(AccountServiceUnavailableException.class);
        assertThatThrownBy(this::someDebit).isInstanceOf(AccountServiceUnavailableException.class);
        assertThat(breaker.getState()).isEqualTo(State.OPEN);

        // The service comes back, and the waiting time of the breaker is over.
        fake.reset();
        breaker.transitionToHalfOpenState();

        someDebit();
        someDebit();

        assertThat(breaker.getState()).isEqualTo(State.CLOSED);
    }

    private OperationResult someDebit() {
        return client.debit(UUID.randomUUID(), UUID.randomUUID(), AMOUNT);
    }
}
