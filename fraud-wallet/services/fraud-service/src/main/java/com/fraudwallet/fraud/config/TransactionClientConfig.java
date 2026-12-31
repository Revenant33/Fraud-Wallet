package com.fraudwallet.fraud.config;

import java.net.http.HttpClient;
import java.time.Duration;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import com.fraudwallet.fraud.client.TransactionClient;

/**
 * How we call transaction-service when an analyst decides. The read timeout is long (10 s) because
 * releasing a transfer runs the debit and the credit before answering. The call carries the shared
 * secret, like every service-to-service call.
 */
@Configuration
public class TransactionClientConfig {

    @Bean
    public RestClient transactionRestClient(
            @Value("${transactions.base-url:http://transaction-service:8080}") String baseUrl,
            @Value("${internal.shared-secret}") String secret,
            @Value("${transactions.connect-timeout-ms:1000}") long connectTimeoutMs,
            @Value("${transactions.read-timeout-ms:10000}") long readTimeoutMs) {
        HttpClient httpClient = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(Duration.ofMillis(connectTimeoutMs))
                .build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(httpClient);
        factory.setReadTimeout(Duration.ofMillis(readTimeoutMs));
        return RestClient.builder()
                .baseUrl(baseUrl)
                .requestFactory(factory)
                .defaultHeader("X-Internal-Auth", secret)
                .build();
    }

    @Bean
    public TransactionClient transactionClient(RestClient transactionRestClient) {
        return new TransactionClient(transactionRestClient);
    }
}
