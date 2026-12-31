package com.fraudwallet.fraud.client;

import java.util.UUID;

import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * Asks account-service to freeze or unfreeze an account. Both calls are safe to repeat on the
 * other side (freezing a frozen account changes nothing).
 */
public class AccountClient {

    /** account-service could not be reached or failed. Nothing was changed as far as we know. */
    public static class AccountUnavailableException extends RuntimeException {
        public AccountUnavailableException(String message, Throwable cause) {
            super(message, cause);
        }
    }

    private final RestClient restClient;

    public AccountClient(RestClient restClient) {
        this.restClient = restClient;
    }

    /** Blocks the account's outgoing payments. Returns false if the account does not exist or is closed. */
    public boolean freeze(UUID accountId) {
        return post(accountId, "freeze");
    }

    /** Lifts the block. Returns false if the account does not exist or is closed. */
    public boolean unfreeze(UUID accountId) {
        return post(accountId, "unfreeze");
    }

    private boolean post(UUID accountId, String action) {
        try {
            restClient.post().uri("/internal/accounts/{id}/{action}", accountId, action)
                    .retrieve().toBodilessEntity();
            return true;
        } catch (HttpClientErrorException.NotFound | HttpClientErrorException.Conflict nothingToDo) {
            return false; // unknown account, or a closed one: there is nothing to freeze
        } catch (RestClientException failure) {
            throw new AccountUnavailableException(
                    "account-service call failed: " + failure.getClass().getSimpleName(), failure);
        }
    }
}
