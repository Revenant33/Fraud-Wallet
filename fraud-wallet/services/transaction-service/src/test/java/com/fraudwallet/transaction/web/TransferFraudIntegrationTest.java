package com.fraudwallet.transaction.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import com.fraudwallet.transaction.support.FakeAccountService;
import com.fraudwallet.transaction.support.FakeFraudService;

import io.github.resilience4j.circuitbreaker.CircuitBreaker;

/**
 * Transfers with the fraud check switched on, against a fake fraud-service and a fake
 * account-service, with the real application and a real PostgreSQL. Docker must be running.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class TransferFraudIntegrationTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    private static final FakeAccountService ACCOUNTS = new FakeAccountService();
    private static final FakeFraudService FRAUD = new FakeFraudService();

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("accounts.base-url", ACCOUNTS::baseUrl);
        registry.add("accounts.retry.initial-backoff-ms", () -> "10");
        registry.add("fraud.enabled", () -> "true");
        registry.add("fraud.base-url", FRAUD::baseUrl);
    }

    @AfterAll
    static void stop() {
        ACCOUNTS.close();
        FRAUD.close();
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private CircuitBreaker fraudCircuitBreaker;

    @BeforeEach
    void setUp() {
        ACCOUNTS.reset();
        FRAUD.reset();
        fraudCircuitBreaker.reset();
    }

    private MockHttpServletRequestBuilder send(String key) {
        return post("/api/transfers")
                .header("Idempotency-Key", key)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"fromAccountId\":\"" + UUID.randomUUID() + "\",\"toAccountId\":\""
                        + UUID.randomUUID() + "\",\"amount\":75.00}");
    }

    @Test
    void allow_theTransferCompletes() throws Exception {
        FRAUD.answer("ALLOW");

        mockMvc.perform(send("f1"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("COMPLETED"));
        assertThat(FRAUD.received()).hasSize(1);
    }

    @Test
    void hold_theTransferWaitsUnderReview_andNoMoneyMoves() throws Exception {
        FRAUD.answer("HOLD");

        mockMvc.perform(send("f2"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("UNDER_REVIEW"));
        assertThat(ACCOUNTS.calls()).isEmpty();
    }

    @Test
    void block_theTransferFailsAsFraudBlocked_andNoMoneyMoves() throws Exception {
        FRAUD.answer("BLOCK");

        mockMvc.perform(send("f3"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("FAILED"))
                .andExpect(jsonPath("$.failureCode").value("FRAUD_BLOCKED"));
        assertThat(ACCOUNTS.calls()).isEmpty();
    }

    @Test
    void ifFraudServiceIsSlow_theTransferStillCompletes_withoutWaitingLong() throws Exception {
        FRAUD.delay(2000);

        long start = System.nanoTime();
        mockMvc.perform(send("f4"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("COMPLETED"));
        long elapsedMs = (System.nanoTime() - start) / 1_000_000;

        assertThat(elapsedMs).isLessThan(1500);
    }

    @Test
    void ifFraudServiceFails_theTransferStillCompletes() throws Exception {
        FRAUD.answerWith(500, "{}");

        mockMvc.perform(send("f5"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("COMPLETED"));
    }

    @Test
    void sendingAHeldTransferAgain_doesNotCheckOrMoveAnything() throws Exception {
        FRAUD.answer("HOLD");
        String body = "{\"fromAccountId\":\"" + UUID.randomUUID() + "\",\"toAccountId\":\"" + UUID.randomUUID()
                + "\",\"amount\":75.00}";
        MockHttpServletRequestBuilder request = post("/api/transfers").header("Idempotency-Key", "f6")
                .contentType(MediaType.APPLICATION_JSON).content(body);

        mockMvc.perform(request).andExpect(status().isCreated());
        mockMvc.perform(request).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("UNDER_REVIEW"));

        assertThat(FRAUD.received()).hasSize(1);
        assertThat(ACCOUNTS.calls()).isEmpty();
    }
}
