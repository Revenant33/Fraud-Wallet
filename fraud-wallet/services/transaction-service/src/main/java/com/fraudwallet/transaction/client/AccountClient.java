package com.fraudwallet.transaction.client;

import java.io.IOException;
import java.math.BigDecimal;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.retry.Retry;

/**
 * The only class that talks to account-service. Everything about the network lives here, so
 * the rest of the code just sees "debit" and "credit" and three possible outcomes:
 * <ul>
 *   <li>a result: the operation was applied (or replayed);</li>
 *   <li>{@link AccountRejectedException}: a definitive refusal, nothing moved;</li>
 *   <li>{@link AccountServiceUnavailableException}: unknown outcome, try again later.</li>
 * </ul>
 *
 * Protection layers, from the inside out: a timeout on every call (in the RestClient), a
 * circuit breaker that fails fast when the service is clearly down, and a retry around the
 * breaker for brief glitches. The retry is outermost, so every attempt goes through the
 * breaker and an open breaker stops the retries immediately.
 */
public class AccountClient {

    private static final ObjectMapper JSON = new ObjectMapper();

    private final RestClient restClient;
    private final CircuitBreaker circuitBreaker;
    private final Retry retry;

    public AccountClient(RestClient restClient, CircuitBreaker circuitBreaker, Retry retry) {
        this.restClient = restClient;
        this.circuitBreaker = circuitBreaker;
        this.retry = retry;
    }

    public OperationResult debit(UUID accountId, UUID operationId, BigDecimal amount) {
        return execute("debit", accountId, operationId, amount);
    }

    public OperationResult credit(UUID accountId, UUID operationId, BigDecimal amount) {
        return execute("credit", accountId, operationId, amount);
    }

    /**
     * Who owns this account, and is it usable. Empty if account-service does not know it.
     * Throws {@link AccountServiceUnavailableException} if we could not find out.
     */
    public Optional<AccountSummary> findAccount(UUID accountId) {
        // Retried like every call, but deliberately NOT counted by the circuit breaker: the breaker
        // protects the money-moving calls (debit/credit), and read-only lookups must not change
        // when it opens.
        Supplier<Optional<AccountSummary>> attempt = () -> fetchAccount(accountId);
        return Retry.decorateSupplier(retry, attempt).get();
    }

    private Optional<AccountSummary> fetchAccount(UUID accountId) {
        try {
            AccountSummary summary = restClient.get()
                    .uri("/internal/accounts/{accountId}", accountId)
                    .retrieve()
                    .body(AccountSummary.class);
            if (summary == null) {
                throw new AccountServiceUnavailableException("account-service sent an empty answer");
            }
            return Optional.of(summary);
        } catch (HttpClientErrorException.NotFound notFound) {
            return Optional.empty();
        } catch (HttpClientErrorException clientError) {
            int value = clientError.getStatusCode().value();
            if (value == HttpStatus.REQUEST_TIMEOUT.value() || value == HttpStatus.TOO_MANY_REQUESTS.value()) {
                throw new AccountServiceUnavailableException("account-service answered " + value);
            }
            throw new AccountRejectedException("REQUEST_REJECTED");
        } catch (HttpServerErrorException serverError) {
            throw new AccountServiceUnavailableException(
                    "account-service answered " + serverError.getStatusCode().value());
        } catch (RestClientException e) {
            throw new AccountServiceUnavailableException("account-service call failed: " + e.getClass().getSimpleName(), e);
        }
    }

    private OperationResult execute(String direction, UUID accountId, UUID operationId, BigDecimal amount) {
        Supplier<OperationResult> attempt = () -> post(direction, accountId, operationId, amount);
        Supplier<OperationResult> guarded = CircuitBreaker.decorateSupplier(circuitBreaker, attempt);
        Supplier<OperationResult> resilient = Retry.decorateSupplier(retry, guarded);
        try {
            return resilient.get();
        } catch (CallNotPermittedException open) {
            throw new AccountServiceUnavailableException("Circuit breaker is open: account-service is not being called", open);
        }
    }

    private OperationResult post(String direction, UUID accountId, UUID operationId, BigDecimal amount) {
        try {
            OperationResult result = restClient.post()
                    .uri("/internal/accounts/{accountId}/{direction}", accountId, direction)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(new OperationRequest(operationId, amount))
                    .retrieve()
                    .onStatus(HttpStatusCode::is4xxClientError, (request, response) -> {
                        throw interpretClientError(response.getStatusCode(), response.getBody());
                    })
                    .onStatus(HttpStatusCode::is5xxServerError, (request, response) -> {
                        throw new AccountServiceUnavailableException(
                                "account-service answered " + response.getStatusCode().value());
                    })
                    .body(OperationResult.class);
            if (result == null) {
                throw new AccountServiceUnavailableException("account-service sent an empty answer");
            }
            return result;
        } catch (RestClientException e) {
            // Timeout, connection refused, connection reset, unreadable answer: outcome unknown.
            throw new AccountServiceUnavailableException("account-service call failed: " + e.getClass().getSimpleName(), e);
        }
    }

    /** 408 and 429 mean "not now", the other 4xx mean "no". */
    private static RuntimeException interpretClientError(HttpStatusCode status, java.io.InputStream body) {
        int value = status.value();
        if (value == HttpStatus.REQUEST_TIMEOUT.value() || value == HttpStatus.TOO_MANY_REQUESTS.value()) {
            return new AccountServiceUnavailableException("account-service answered " + value);
        }
        if (value == HttpStatus.NOT_FOUND.value()) {
            return new AccountRejectedException("ACCOUNT_NOT_FOUND");
        }
        if (value == HttpStatus.CONFLICT.value()) {
            return new AccountRejectedException(readCode(body));
        }
        return new AccountRejectedException("REQUEST_REJECTED");
    }

    private static String readCode(java.io.InputStream body) {
        try {
            JsonNode node = JSON.readTree(body);
            JsonNode code = node == null ? null : node.get("code");
            return code != null && code.isTextual() ? code.asText() : "REQUEST_REJECTED";
        } catch (IOException e) {
            return "REQUEST_REJECTED";
        }
    }
}
