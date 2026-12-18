package com.fraudwallet.transaction.config;

import java.net.http.HttpClient;
import java.time.Duration;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import com.fraudwallet.transaction.client.AccountClient;
import com.fraudwallet.transaction.client.AccountServiceUnavailableException;

import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.core.IntervalFunction;
import io.github.resilience4j.retry.Retry;
import io.github.resilience4j.retry.RetryConfig;

/**
 * Builds the HTTP client, the circuit breaker and the retry policy for account-service from
 * the {@code accounts.*} properties. The static builders are public so tests can build the
 * same objects with their own, faster values.
 */
@Configuration
public class AccountClientConfig {

    private static final Logger log = LoggerFactory.getLogger(AccountClientConfig.class);

    @Bean
    public RestClient accountsRestClient(@Value("${accounts.base-url}") String baseUrl,
                                         @Value("${accounts.connect-timeout-ms}") long connectTimeoutMs,
                                         @Value("${accounts.read-timeout-ms}") long readTimeoutMs,
                                         @Value("${internal.shared-secret}") String internalSecret) {
        // Every call to account-service proves it comes from inside the platform.
        return buildRestClient(baseUrl, connectTimeoutMs, readTimeoutMs).mutate()
                .defaultHeader("X-Internal-Auth", internalSecret)
                .build();
    }

    @Bean
    public CircuitBreaker accountsCircuitBreaker(
            @Value("${accounts.circuit-breaker.sliding-window-size}") int windowSize,
            @Value("${accounts.circuit-breaker.minimum-calls}") int minimumCalls,
            @Value("${accounts.circuit-breaker.failure-rate-threshold}") float failureRateThreshold,
            @Value("${accounts.circuit-breaker.open-duration-ms}") long openDurationMs) {
        return buildCircuitBreaker(windowSize, minimumCalls, failureRateThreshold, openDurationMs);
    }

    @Bean
    public Retry accountsRetry(@Value("${accounts.retry.max-attempts}") int maxAttempts,
                               @Value("${accounts.retry.initial-backoff-ms}") long initialBackoffMs) {
        return buildRetry(maxAttempts, initialBackoffMs);
    }

    @Bean
    public AccountClient accountClient(RestClient accountsRestClient, CircuitBreaker accountsCircuitBreaker,
                                       Retry accountsRetry) {
        return new AccountClient(accountsRestClient, accountsCircuitBreaker, accountsRetry);
    }

    public static RestClient buildRestClient(String baseUrl, long connectTimeoutMs, long readTimeoutMs) {
        // HTTP/1.1 explicitly: the JDK client would otherwise first try to upgrade to HTTP/2.
        HttpClient httpClient = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(Duration.ofMillis(connectTimeoutMs))
                .build();
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
        requestFactory.setReadTimeout(Duration.ofMillis(readTimeoutMs));
        return RestClient.builder()
                .baseUrl(baseUrl)
                .requestFactory(requestFactory)
                .build();
    }

    /**
     * Only "unknown outcome" failures count against the breaker. A refusal such as
     * INSUFFICIENT_FUNDS proves the service is alive, so it counts as a success.
     */
    public static CircuitBreaker buildCircuitBreaker(int windowSize, int minimumCalls,
                                                     float failureRateThreshold, long openDurationMs) {
        CircuitBreakerConfig config = CircuitBreakerConfig.custom()
                .slidingWindowType(CircuitBreakerConfig.SlidingWindowType.COUNT_BASED)
                .slidingWindowSize(windowSize)
                .minimumNumberOfCalls(minimumCalls)
                .failureRateThreshold(failureRateThreshold)
                .waitDurationInOpenState(Duration.ofMillis(openDurationMs))
                .permittedNumberOfCallsInHalfOpenState(2)
                .recordExceptions(AccountServiceUnavailableException.class)
                .build();
        CircuitBreaker breaker = CircuitBreaker.of("account-service", config);
        breaker.getEventPublisher().onStateTransition(event -> log.warn("Circuit breaker: {}", event));
        return breaker;
    }

    /** Retries only "unknown outcome" failures, waiting longer each time (exponential backoff). */
    public static Retry buildRetry(int maxAttempts, long initialBackoffMs) {
        RetryConfig config = RetryConfig.custom()
                .maxAttempts(maxAttempts)
                .intervalFunction(IntervalFunction.ofExponentialBackoff(Duration.ofMillis(initialBackoffMs), 2.0))
                .retryExceptions(AccountServiceUnavailableException.class)
                .build();
        Retry retry = Retry.of("account-service", config);
        retry.getEventPublisher().onRetry(event -> log.warn("Retrying account-service call: {}", event));
        return retry;
    }
}
