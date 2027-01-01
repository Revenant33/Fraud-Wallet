package com.fraudwallet.fraud.client;

import java.util.List;
import java.util.Map;

import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import com.fraudwallet.fraud.service.Features;
import com.fraudwallet.fraud.service.ModelUnavailableException;

/** The only class that talks to model-service (contract: docs/ml/CONTRACT.md). */
public class ModelClient {

    public static final int SCHEMA_VERSION = 1;

    public record ScoreRequest(int schemaVersion, Features features) {
    }

    public record Reason(String feature, double impact) {
    }

    public record ScoreResponse(double score, String modelVersion, List<Reason> reasons) {
    }

    /** What GET /model returns: identity and OFFLINE evaluation results of the model (no weights). */
    public record ModelInfo(String modelVersion, String type, List<String> features,
                            Map<String, Object> metrics, String trainedOn, String evaluation) {
    }

    private final RestClient restClient;

    public ModelClient(RestClient restClient) {
        this.restClient = restClient;
    }

    /** Asks the model who it is and how it did offline. Any failure becomes {@link ModelUnavailableException}. */
    public ModelInfo info() {
        try {
            ModelInfo info = restClient.get().uri("/model").retrieve().body(ModelInfo.class);
            if (info == null || info.modelVersion() == null) {
                throw new ModelUnavailableException("model-service gave an unusable answer", null);
            }
            return info;
        } catch (ModelUnavailableException e) {
            throw e;
        } catch (RestClientException | IllegalArgumentException e) {
            throw new ModelUnavailableException("model-service call failed: " + e.getClass().getSimpleName(), e);
        }
    }

    /** Asks the model for a score. Any failure becomes {@link ModelUnavailableException}. */
    public ScoreResponse score(Features features) {
        try {
            ScoreResponse response = restClient.post()
                    .uri("/score")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(new ScoreRequest(SCHEMA_VERSION, features))
                    .retrieve()
                    .body(ScoreResponse.class);
            if (response == null || response.modelVersion() == null
                    || response.score() < 0 || response.score() > 1) {
                throw new ModelUnavailableException("model-service gave an unusable answer", null);
            }
            return response;
        } catch (ModelUnavailableException e) {
            throw e;
        } catch (RestClientException | IllegalArgumentException e) {
            throw new ModelUnavailableException("model-service call failed: " + e.getClass().getSimpleName(), e);
        }
    }
}
