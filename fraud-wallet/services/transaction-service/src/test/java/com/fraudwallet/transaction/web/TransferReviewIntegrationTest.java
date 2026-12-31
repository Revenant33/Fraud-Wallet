package com.fraudwallet.transaction.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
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

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fraudwallet.transaction.support.FakeAccountService;
import com.fraudwallet.transaction.support.FakeFraudService;

import io.github.resilience4j.circuitbreaker.CircuitBreaker;

/**
 * The analyst's decision about a held transfer, as fraud-service sends it: release (money moves)
 * or reject (nothing moves). Fake account-service and fake fraud-service, real PostgreSQL.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class TransferReviewIntegrationTest {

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

    @Autowired
    private ObjectMapper json;

    @BeforeEach
    void setUp() {
        ACCOUNTS.reset();
        FRAUD.reset();
        fraudCircuitBreaker.reset();
    }

    /** Sends a transfer while the fraud check answers {@code verdict}; returns the transfer id. */
    private String transfer(String verdict, String key) throws Exception {
        FRAUD.answer(verdict);
        String body = mockMvc.perform(post("/api/transfers").header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fromAccountId\":\"" + UUID.randomUUID() + "\",\"toAccountId\":\""
                                + UUID.randomUUID() + "\",\"amount\":3000.00}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return json.readTree(body).get("id").asText();
    }

    private MockHttpServletRequestBuilder internal(String id, String action) {
        return post("/internal/transfers/" + id + "/" + action).header("X-Internal-Auth", "test-secret");
    }

    @Test
    void theFraudCheckTellsFraudServiceWhichTransferItIs() throws Exception {
        String id = transfer("HOLD", "r0");

        assertThat(FRAUD.received()).hasSize(1);
        assertThat(FRAUD.received().get(0).body()).contains("\"transferId\":\"" + id + "\"");
    }

    @Test
    void release_movesTheMoney_andIsNotCheckedAgain() throws Exception {
        String id = transfer("HOLD", "r1");
        assertThat(ACCOUNTS.calls()).isEmpty();

        mockMvc.perform(internal(id, "release"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"));

        assertThat(ACCOUNTS.calls()).hasSize(2); // one debit, one credit
        assertThat(FRAUD.received()).hasSize(1); // the fast check did not run a second time
    }

    @Test
    void releasingTwice_movesTheMoneyOnlyOnce() throws Exception {
        String id = transfer("HOLD", "r2");

        mockMvc.perform(internal(id, "release")).andExpect(status().isOk());
        mockMvc.perform(internal(id, "release"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"));

        assertThat(ACCOUNTS.calls()).hasSize(2);
    }

    @Test
    void reject_failsTheTransfer_andNoMoneyMoves() throws Exception {
        String id = transfer("HOLD", "r3");

        mockMvc.perform(internal(id, "reject"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("FAILED"))
                .andExpect(jsonPath("$.failureCode").value("REJECTED_BY_ANALYST"));
        mockMvc.perform(internal(id, "reject")).andExpect(status().isOk()); // asking again is harmless

        assertThat(ACCOUNTS.calls()).isEmpty();
    }

    @Test
    void aRejectedTransferCannotBeReleased_andACompletedOneCannotBeRejected() throws Exception {
        String rejected = transfer("HOLD", "r4");
        mockMvc.perform(internal(rejected, "reject")).andExpect(status().isOk());
        mockMvc.perform(internal(rejected, "release"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("TRANSFER_NOT_HELD"));

        String completed = transfer("ALLOW", "r5");
        mockMvc.perform(internal(completed, "reject"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail", containsString("not waiting for review")));
        mockMvc.perform(internal(completed, "release")).andExpect(status().isConflict());
    }

    @Test
    void anUnknownTransfer_is404() throws Exception {
        mockMvc.perform(internal(UUID.randomUUID().toString(), "release")).andExpect(status().isNotFound());
    }
}
