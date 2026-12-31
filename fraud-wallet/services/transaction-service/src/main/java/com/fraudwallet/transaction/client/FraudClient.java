package com.fraudwallet.transaction.client;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;

import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;

/**
 * Calls fraud-service's fast check, and NEVER lets a problem there stop a transfer.
 *
 * Whatever goes wrong (timeout, error, bad answer, switched off, circuit breaker open) the answer
 * is "empty", and the caller lets the transfer go ahead marked UNCHECKED. This is the fail-safe
 * of ADR 0005: the fraud check is helpful, but money must keep moving if it is down.
 *
 * There is no retry on purpose: the customer is waiting, and the timeout is only a few hundred
 * milliseconds. The circuit breaker stops us waiting for that timeout on every transfer while
 * fraud-service is clearly down.
 */
public class FraudClient implements FraudChecker {

    private static final Logger log = LoggerFactory.getLogger(FraudClient.class);

    public record CheckRequest(UUID fromAccountId, UUID toAccountId, BigDecimal amount, UUID transferId) {
    }

    public record RuleHit(String code, String decision, String message) {
    }

    public record CheckResponse(String decision, List<RuleHit> rules) {
    }

    private final RestClient restClient;
    private final CircuitBreaker circuitBreaker;
    private final boolean enabled;

    public FraudClient(RestClient restClient, CircuitBreaker circuitBreaker, boolean enabled) {
        this.restClient = restClient;
        this.circuitBreaker = circuitBreaker;
        this.enabled = enabled;
    }

    @Override
    public Optional<FraudVerdict> check(UUID fromAccountId, UUID toAccountId, BigDecimal amount) {
        return check(null, fromAccountId, toAccountId, amount);
    }

    @Override
    public Optional<FraudVerdict> check(UUID transferId, UUID fromAccountId, UUID toAccountId, BigDecimal amount) {
        if (!enabled) {
            return Optional.empty();
        }
        try {
            Supplier<CheckResponse> call = () -> restClient.post()
                    .uri("/internal/check")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(new CheckRequest(fromAccountId, toAccountId, amount, transferId))
                    .retrieve()
                    .body(CheckResponse.class);
            CheckResponse response = CircuitBreaker.decorateSupplier(circuitBreaker, call).get();
            if (response == null || response.decision() == null) {
                log.warn("Fraud check gave an empty answer: the transfer goes ahead unchecked");
                return Optional.empty();
            }
            return Optional.of(FraudVerdict.valueOf(response.decision()));
        } catch (CallNotPermittedException open) {
            log.warn("Fraud check skipped (circuit breaker open): the transfer goes ahead unchecked");
            return Optional.empty();
        } catch (RuntimeException failure) {
            log.warn("Fraud check failed ({}): the transfer goes ahead unchecked", failure.getClass().getSimpleName());
            return Optional.empty();
        }
    }
}
