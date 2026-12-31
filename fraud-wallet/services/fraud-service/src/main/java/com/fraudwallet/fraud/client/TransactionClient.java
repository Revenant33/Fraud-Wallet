package com.fraudwallet.fraud.client;

import java.util.UUID;

import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * Tells transaction-service what the analyst decided about a held transfer. Both calls are safe to
 * repeat on the other side, so if we did not get an answer we can simply ask again.
 */
public class TransactionClient {

    /** transaction-service has no such transfer. */
    public static class TransferMissingException extends RuntimeException {
    }

    /** The transfer is not waiting for review (any more): it was already released, rejected or never held. */
    public static class TransferNotHeldException extends RuntimeException {
    }

    /** transaction-service could not be reached or failed. Nothing was changed as far as we know. */
    public static class TransactionUnavailableException extends RuntimeException {
        public TransactionUnavailableException(String message, Throwable cause) {
            super(message, cause);
        }
    }

    private final RestClient restClient;

    public TransactionClient(RestClient restClient) {
        this.restClient = restClient;
    }

    /** The analyst approved: the held transfer continues and the money moves. */
    public void release(UUID transferId) {
        post(transferId, "release");
    }

    /** The analyst refused: the held transfer fails and nothing moves. */
    public void reject(UUID transferId) {
        post(transferId, "reject");
    }

    private void post(UUID transferId, String action) {
        try {
            restClient.post().uri("/internal/transfers/{id}/{action}", transferId, action)
                    .retrieve().toBodilessEntity();
        } catch (HttpClientErrorException.NotFound notFound) {
            throw new TransferMissingException();
        } catch (HttpClientErrorException.Conflict conflict) {
            throw new TransferNotHeldException();
        } catch (RestClientException failure) {
            throw new TransactionUnavailableException(
                    "transaction-service call failed: " + failure.getClass().getSimpleName(), failure);
        }
    }
}
