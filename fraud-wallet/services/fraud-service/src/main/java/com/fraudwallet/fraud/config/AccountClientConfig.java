package com.fraudwallet.fraud.config;

import java.net.http.HttpClient;
import java.time.Duration;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import com.fraudwallet.fraud.client.AccountClient;

/** How we call account-service: short timeouts, and the shared secret on every call. */
@Configuration
public class AccountClientConfig {

    @Bean
    public RestClient accountRestClient(
            @Value("${accounts.base-url:http://account-service:8080}") String baseUrl,
            @Value("${internal.shared-secret}") String secret,
            @Value("${accounts.connect-timeout-ms:1000}") long connectTimeoutMs,
            @Value("${accounts.read-timeout-ms:3000}") long readTimeoutMs) {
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
    public AccountClient accountClient(RestClient accountRestClient) {
        return new AccountClient(accountRestClient);
    }
}
