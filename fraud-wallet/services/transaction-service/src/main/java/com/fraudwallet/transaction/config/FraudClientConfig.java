package com.fraudwallet.transaction.config;

import java.time.Duration;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;

import com.fraudwallet.transaction.client.FraudClient;
import com.fraudwallet.transaction.client.FraudEventsClient;

import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;

/**
 * How we call fraud-service. Every value has a default, and can be changed in application.yml or
 * with an environment variable (FRAUD_BASE_URL, FRAUD_ENABLED, FRAUD_READ_TIMEOUT_MS...).
 *
 * The timeouts are short on purpose (ADR 0005): the customer is waiting, so past about 300 ms
 * we stop waiting and let the transfer go ahead unchecked.
 */
@Configuration
public class FraudClientConfig {

    private static final Logger log = LoggerFactory.getLogger(FraudClientConfig.class);

    @Bean
    public RestClient fraudRestClient(@Value("${fraud.base-url:http://fraud-service:8080}") String baseUrl,
                                      @Value("${fraud.connect-timeout-ms:200}") long connectTimeoutMs,
                                      @Value("${fraud.read-timeout-ms:300}") long readTimeoutMs,
                                      @Value("${internal.shared-secret}") String internalSecret) {
        return AccountClientConfig.buildRestClient(baseUrl, connectTimeoutMs, readTimeoutMs).mutate()
                .defaultHeader("X-Internal-Auth", internalSecret)
                .build();
    }

    @Bean
    public CircuitBreaker fraudCircuitBreaker() {
        CircuitBreakerConfig config = CircuitBreakerConfig.custom()
                .slidingWindowType(CircuitBreakerConfig.SlidingWindowType.COUNT_BASED)
                .slidingWindowSize(10)
                .minimumNumberOfCalls(5)
                .failureRateThreshold(50)
                .waitDurationInOpenState(Duration.ofSeconds(10))
                .permittedNumberOfCallsInHalfOpenState(2)
                .build();
        CircuitBreaker breaker = CircuitBreaker.of("fraud-service", config);
        breaker.getEventPublisher().onStateTransition(event -> log.warn("Fraud circuit breaker: {}", event));
        return breaker;
    }

    @Bean
    public FraudClient fraudClient(RestClient fraudRestClient, CircuitBreaker fraudCircuitBreaker,
                                   @Value("${fraud.enabled:true}") boolean enabled) {
        return new FraudClient(fraudRestClient, fraudCircuitBreaker, enabled);
    }

    /** A separate client for the outbox events: nobody is waiting on these, so the timeouts are more generous. */
    @Bean
    public RestClient fraudEventsRestClient(@Value("${fraud.base-url:http://fraud-service:8080}") String baseUrl,
                                            @Value("${internal.shared-secret}") String internalSecret) {
        return AccountClientConfig.buildRestClient(baseUrl, 1000, 2000).mutate()
                .defaultHeader("X-Internal-Auth", internalSecret)
                .build();
    }

    @Bean
    public FraudEventsClient fraudEventsClient(RestClient fraudEventsRestClient) {
        return new FraudEventsClient(fraudEventsRestClient);
    }
}
