package com.fraudwallet.gateway;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.reactive.server.WebTestClient;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class GatewaySecurityTest {

    @Autowired
    private WebTestClient client;

    @Test
    void apiWithoutToken_isRejected() {
        client.get().uri("/api/accounts/00000000-0000-0000-0000-000000000000")
                .exchange()
                .expectStatus().isUnauthorized();
    }

    @Test
    void apiWithGarbageToken_isRejected() {
        client.get().uri("/api/accounts/00000000-0000-0000-0000-000000000000")
                .header("Authorization", "Bearer not-a-real-token")
                .exchange()
                .expectStatus().isUnauthorized();
    }

    @Test
    void reviewQueueWithoutToken_isRejected() {
        client.get().uri("/api/review/cases")
                .exchange()
                .expectStatus().isUnauthorized();
    }

    @Test
    void healthCheck_staysPublic() {
        client.get().uri("/actuator/health")
                .exchange()
                .expectStatus().isOk();
    }
}