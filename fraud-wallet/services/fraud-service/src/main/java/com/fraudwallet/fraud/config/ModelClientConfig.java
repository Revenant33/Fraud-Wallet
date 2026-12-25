package com.fraudwallet.fraud.config;

import java.net.http.HttpClient;
import java.time.Duration;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.web.client.RestClient;

import com.fraudwallet.fraud.client.ModelClient;

/**
 * How we call model-service. Defaults follow the contract (about 300 ms), and every value can be
 * overridden with an environment variable (MODEL_BASE_URL, MODEL_READ_TIMEOUT_MS...).
 * model-service has no published port and no secret: it is only reachable from inside the network.
 */
@Configuration
@EnableScheduling
public class ModelClientConfig {

    @Bean
    public RestClient modelRestClient(@Value("${model.base-url:http://model-service:8000}") String baseUrl,
                                      @Value("${model.connect-timeout-ms:200}") long connectTimeoutMs,
                                      @Value("${model.read-timeout-ms:300}") long readTimeoutMs) {
        HttpClient httpClient = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(Duration.ofMillis(connectTimeoutMs))
                .build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(httpClient);
        factory.setReadTimeout(Duration.ofMillis(readTimeoutMs));
        return RestClient.builder().baseUrl(baseUrl).requestFactory(factory).build();
    }

    @Bean
    public ModelClient modelClient(RestClient modelRestClient) {
        return new ModelClient(modelRestClient);
    }
}
