package com.fraudwallet.transaction.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import com.fraudwallet.transaction.support.FakeAccountService;
import com.fraudwallet.transaction.support.FakeAccountService.FakeResponse;
import com.fraudwallet.transaction.support.FakeAccountService.RecordedCall;
import com.jayway.jsonpath.JsonPath;

import io.github.resilience4j.circuitbreaker.CircuitBreaker;

/**
 * The whole service: real HTTP layer, real PostgreSQL (Testcontainers, Flyway migrations
 * included), real HTTP client, and a fake account-service whose behaviour each test controls.
 * Docker must be running.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class TransferApiIntegrationTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    private static final FakeAccountService ACCOUNTS = new FakeAccountService();

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("accounts.base-url", ACCOUNTS::baseUrl);
        // Keep the tests fast: short pauses between retries, and a short read timeout.
        registry.add("accounts.retry.initial-backoff-ms", () -> "10");
        registry.add("accounts.read-timeout-ms", () -> "1000");
    }

    @AfterAll
    static void stopFake() {
        ACCOUNTS.close();
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private CircuitBreaker accountsCircuitBreaker;

    private final UUID from = UUID.randomUUID();
    private final UUID to = UUID.randomUUID();

    @BeforeEach
    void resetCollaborators() {
        ACCOUNTS.reset();
        accountsCircuitBreaker.reset(); // the breaker is shared by all tests of this context
    }

    @Test
    void aTransfer_debitsThenCredits_andCompletes() throws Exception {
        transfer("key-happy", "25.50")
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", org.hamcrest.Matchers.startsWith("/api/transfers/")))
                .andExpect(jsonPath("$.status").value("COMPLETED"))
                .andExpect(jsonPath("$.amount").value(25.5))
                .andExpect(jsonPath("$.failureCode").doesNotExist())
                .andExpect(jsonPath("$.lastError").doesNotExist());

        List<RecordedCall> calls = ACCOUNTS.calls();
        assertThat(calls).hasSize(2);
        assertThat(calls.get(0).path()).isEqualTo("/internal/accounts/" + from + "/debit");
        assertThat(calls.get(1).path()).isEqualTo("/internal/accounts/" + to + "/credit");
    }

    @Test
    void repeatingTheRequest_returnsTheSameTransfer_andMovesNothingAgain() throws Exception {
        String id = idOf(transfer("key-replay", "10.00").andExpect(status().isCreated()).andReturn());

        transfer("key-replay", "10.00")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(id))
                .andExpect(jsonPath("$.status").value("COMPLETED"));

        assertThat(ACCOUNTS.calls()).hasSize(2); // still only the original debit and credit
    }

    @Test
    void theSameKeyForADifferentTransfer_isRefused() throws Exception {
        transfer("key-reused", "10.00").andExpect(status().isCreated());

        transfer("key-reused", "11.00")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_REUSED"));
    }

    @Test
    void insufficientFunds_failsTheTransfer_withoutCrediting() throws Exception {
        ACCOUNTS.alwaysAnswer(FakeResponse.rejected(409, "INSUFFICIENT_FUNDS"));

        transfer("key-poor", "500.00")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("FAILED"))
                .andExpect(jsonPath("$.failureCode").value("INSUFFICIENT_FUNDS"));

        assertThat(ACCOUNTS.calls()).hasSize(1); // only the refused debit
    }

    @Test
    void aRefusedCredit_givesTheMoneyBack() throws Exception {
        ACCOUNTS.behave(call -> call.path().equals("/internal/accounts/" + to + "/credit")
                ? FakeResponse.rejected(409, "ACCOUNT_NOT_ACTIVE")
                : FakeResponse.success());

        transfer("key-refund", "40.00")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("FAILED"))
                .andExpect(jsonPath("$.failureCode").value("ACCOUNT_NOT_ACTIVE"));

        List<RecordedCall> calls = ACCOUNTS.calls();
        assertThat(calls).hasSize(3);
        assertThat(calls.get(0).path()).isEqualTo("/internal/accounts/" + from + "/debit");
        assertThat(calls.get(1).path()).isEqualTo("/internal/accounts/" + to + "/credit");
        assertThat(calls.get(2).path()).isEqualTo("/internal/accounts/" + from + "/credit"); // the refund
    }

    @Test
    void whenAccountServiceIsDown_theTransferWaits_andResumesWithTheSameOperationId() throws Exception {
        ACCOUNTS.alwaysAnswer(FakeResponse.unavailable());

        String id = idOf(transfer("key-down", "15.00")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andReturn());
        int failedAttempts = ACCOUNTS.calls().size();
        assertThat(failedAttempts).isEqualTo(3); // 1 call + 2 retries

        // The service is back. The client sends the same request again.
        ACCOUNTS.reset();
        transfer("key-down", "15.00")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(id))
                .andExpect(jsonPath("$.status").value("COMPLETED"));

        // Every debit, failed or not, used one and the same operation id.
        assertThat(ACCOUNTS.calls().stream().filter(RecordedCall::isDebit).map(RecordedCall::operationId).distinct())
                .hasSize(1);
    }

    @Test
    void whenTheCreditCannotBeConfirmed_theMoneyIsNotDebitedTwiceOnResume() throws Exception {
        ACCOUNTS.behave(call -> call.isDebit() ? FakeResponse.success() : FakeResponse.unavailable());

        transfer("key-half", "15.00")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("DEBITED"));
        long debitsSoFar = ACCOUNTS.calls().stream().filter(RecordedCall::isDebit).count();
        assertThat(debitsSoFar).isEqualTo(1);

        ACCOUNTS.reset();
        transfer("key-half", "15.00")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"));

        // After the resume there was no new debit, only the credit.
        assertThat(ACCOUNTS.calls()).hasSize(1);
        assertThat(ACCOUNTS.calls().get(0).path()).isEqualTo("/internal/accounts/" + to + "/credit");
    }

    @Test
    void getReturnsTheStoredTransfer() throws Exception {
        String id = idOf(transfer("key-get", "5.00").andExpect(status().isCreated()).andReturn());

        mockMvc.perform(get("/api/transfers/{id}", id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(id))
                .andExpect(jsonPath("$.status").value("COMPLETED"));
    }

    @Test
    void getOfAnUnknownTransfer_returns404() throws Exception {
        mockMvc.perform(get("/api/transfers/{id}", UUID.randomUUID()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.title").value("Transfer not found"));
    }

    @Test
    void missingIdempotencyKey_isRejected() throws Exception {
        mockMvc.perform(post("/api/transfers")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(from, to, "10.00")))
                .andExpect(status().isBadRequest());

        assertThat(ACCOUNTS.calls()).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "-5", "0.001", "1000000.01"})
    void invalidAmounts_areRejected_beforeAnyCall(String amount) throws Exception {
        transfer("key-invalid-amount", amount)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.amount").exists());

        assertThat(ACCOUNTS.calls()).isEmpty();
    }

    @Test
    void missingFields_areRejected() throws Exception {
        mockMvc.perform(post("/api/transfers")
                        .header("Idempotency-Key", "key-missing")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.fromAccountId").exists())
                .andExpect(jsonPath("$.errors.toAccountId").exists())
                .andExpect(jsonPath("$.errors.amount").exists());
    }

    @Test
    void transferringToTheSameAccount_isRejected() throws Exception {
        mockMvc.perform(post("/api/transfers")
                        .header("Idempotency-Key", "key-same")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(from, from, "10.00")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Invalid transfer"));

        assertThat(ACCOUNTS.calls()).isEmpty();
    }

    @Test
    void unknownJsonFields_areRejected() throws Exception {
        mockMvc.perform(post("/api/transfers")
                        .header("Idempotency-Key", "key-extra")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fromAccountId\":\"" + from + "\",\"toAccountId\":\"" + to
                                + "\",\"amount\":10.00,\"status\":\"COMPLETED\"}"))
                .andExpect(status().isBadRequest());

        assertThat(ACCOUNTS.calls()).isEmpty();
    }

    // ---- helpers -------------------------------------------------------------------------

    private ResultActions transfer(String idempotencyKey, String amount) throws Exception {
        return mockMvc.perform(post("/api/transfers")
                .header("Idempotency-Key", idempotencyKey)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body(from, to, amount)));
    }

    private static String body(UUID fromAccount, UUID toAccount, String amount) {
        return "{\"fromAccountId\":\"" + fromAccount + "\",\"toAccountId\":\"" + toAccount
                + "\",\"amount\":" + amount + "}";
    }

    private static String idOf(MvcResult result) throws Exception {
        return JsonPath.read(result.getResponse().getContentAsString(), "$.id");
    }
}
