package com.fraudwallet.transaction.client;

import org.springframework.http.MediaType;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/** Delivers events to fraud-service. Throws {@link EventDeliveryException} when it cannot. */
public class FraudEventsClient {

    private final RestClient restClient;

    public FraudEventsClient(RestClient restClient) {
        this.restClient = restClient;
    }

    public void sendTransferCompleted(String payloadJson) {
        try {
            restClient.post()
                    .uri("/internal/events/transfer-completed")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(payloadJson)
                    .retrieve()
                    .toBodilessEntity();
        } catch (HttpClientErrorException clientError) {
            int status = clientError.getStatusCode().value();
            boolean temporary = status == 408 || status == 429 || status == 401;
            throw new EventDeliveryException("fraud-service answered " + status, !temporary, clientError);
        } catch (RestClientException e) {
            throw new EventDeliveryException("could not reach fraud-service: " + e.getClass().getSimpleName(), false, e);
        }
    }
}
