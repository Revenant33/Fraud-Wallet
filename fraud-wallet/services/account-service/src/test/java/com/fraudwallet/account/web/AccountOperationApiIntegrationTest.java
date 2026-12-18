package com.fraudwallet.account.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import com.jayway.jsonpath.JsonPath;

/**
 * Debit and credit against a real PostgreSQL. The last two tests fire many requests at the
 * same moment: that is what proves the row lock and the idempotency really hold, which no
 * mock can show. Docker must be running.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class AccountOperationApiIntegrationTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }

    @Autowired
    private MockMvc mockMvc;

    @Test
    void debitThenCredit_updatesTheBalance() throws Exception {
        UUID accountId = openAccount("100.00");

        move("debit", accountId, UUID.randomUUID(), "30.00")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.type").value("DEBIT"))
                .andExpect(jsonPath("$.balanceAfter").value(70.0))
                .andExpect(jsonPath("$.replayed").value(false));

        move("credit", accountId, UUID.randomUUID(), "5.50")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.type").value("CREDIT"))
                .andExpect(jsonPath("$.balanceAfter").value(75.5));

        assertBalance(accountId, 75.5);
    }

    @Test
    void sendingTheSameOperationTwice_movesMoneyOnlyOnce() throws Exception {
        UUID accountId = openAccount("100.00");
        UUID operationId = UUID.randomUUID();

        move("debit", accountId, operationId, "30.00")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.replayed").value(false));

        // Same request again, as a client would after a timeout.
        move("debit", accountId, operationId, "30.00")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.replayed").value(true))
                .andExpect(jsonPath("$.balanceAfter").value(70.0));

        assertBalance(accountId, 70.0);
    }

    @Test
    void overdraft_isRejectedWithAMachineReadableCode_andLeavesTheBalanceUntouched() throws Exception {
        UUID accountId = openAccount("50.00");

        move("debit", accountId, UUID.randomUUID(), "50.01")
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("INSUFFICIENT_FUNDS"))
                .andExpect(jsonPath("$.trace").doesNotExist());

        assertBalance(accountId, 50.0);
    }

    @Test
    void reusingAnOperationIdWithADifferentAmount_isRejected() throws Exception {
        UUID accountId = openAccount("100.00");
        UUID operationId = UUID.randomUUID();
        move("debit", accountId, operationId, "30.00").andExpect(status().isOk());

        move("debit", accountId, operationId, "31.00")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("OPERATION_ID_REUSED"));

        assertBalance(accountId, 70.0);
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "-5", "0.001", "1000000.01"})
    void invalidAmounts_areRejected(String amount) throws Exception {
        UUID accountId = openAccount("100.00");

        move("debit", accountId, UUID.randomUUID(), amount)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.amount").exists());

        assertBalance(accountId, 100.0);
    }

    @Test
    void unknownAccount_returns404() throws Exception {
        move("debit", UUID.randomUUID(), UUID.randomUUID(), "10.00")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.title").value("Account not found"));
    }

    @Test
    void manyConcurrentDebits_neverOverdrawTheAccount() throws Exception {
        UUID accountId = openAccount("100.00");
        int attempts = 20; // 20 x 10.00 against 100.00: exactly 10 can succeed

        ExecutorService pool = Executors.newFixedThreadPool(attempts);
        try {
            List<Future<Integer>> statuses = new ArrayList<>();
            for (int i = 0; i < attempts; i++) {
                statuses.add(pool.submit(() -> move("debit", accountId, UUID.randomUUID(), "10.00")
                        .andReturn().getResponse().getStatus()));
            }

            int accepted = 0;
            int rejected = 0;
            for (Future<Integer> future : statuses) {
                int httpStatus = future.get(60, TimeUnit.SECONDS);
                if (httpStatus == 200) {
                    accepted++;
                } else if (httpStatus == 409) {
                    rejected++;
                }
            }

            assertThat(accepted).isEqualTo(10);
            assertThat(rejected).isEqualTo(10);
        } finally {
            pool.shutdownNow();
        }

        assertBalance(accountId, 0.0);
    }

    @Test
    void manyConcurrentRetriesOfTheSameOperation_applyItExactlyOnce() throws Exception {
        UUID accountId = openAccount("100.00");
        UUID operationId = UUID.randomUUID();
        int attempts = 10;

        ExecutorService pool = Executors.newFixedThreadPool(attempts);
        try {
            List<Future<Boolean>> replayFlags = new ArrayList<>();
            for (int i = 0; i < attempts; i++) {
                replayFlags.add(pool.submit(() -> {
                    MvcResult result = move("debit", accountId, operationId, "10.00")
                            .andExpect(status().isOk())
                            .andReturn();
                    return JsonPath.<Boolean>read(result.getResponse().getContentAsString(), "$.replayed");
                }));
            }

            int appliedForReal = 0;
            for (Future<Boolean> flag : replayFlags) {
                if (!flag.get(60, TimeUnit.SECONDS)) {
                    appliedForReal++;
                }
            }

            assertThat(appliedForReal).isEqualTo(1);
        } finally {
            pool.shutdownNow();
        }

        assertBalance(accountId, 90.0);
    }

    // ---- helpers -------------------------------------------------------------------------

    private UUID openAccount(String deposit) throws Exception {
        MvcResult result = mockMvc.perform(asTestUser(post("/api/accounts")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"initialDeposit\": " + deposit + "}")))
                .andExpect(status().isCreated())
                .andReturn();
        String id = JsonPath.read(result.getResponse().getContentAsString(), "$.id");
        return UUID.fromString(id);
    }

    private ResultActions move(String direction, UUID accountId, UUID operationId, String amount) throws Exception {
        return mockMvc.perform(post("/internal/accounts/{accountId}/{direction}", accountId, direction)
                .header("X-Internal-Auth", "test-secret") // what transaction-service sends
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"operationId\": \"" + operationId + "\", \"amount\": " + amount + "}"));
    }

    @Test
    void internalEndpoints_refuseCallsWithoutTheSecret() throws Exception {
        UUID accountId = openAccount("100.00");

        mockMvc.perform(post("/internal/accounts/{id}/debit", accountId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"operationId\": \"" + UUID.randomUUID() + "\", \"amount\": 10.00}"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/internal/accounts/{id}", accountId)
                        .header("X-Internal-Auth", "wrong"))
                .andExpect(status().isUnauthorized());
        assertBalance(accountId, 100.00); // nothing moved
    }

    @Test
    void theInternalSummary_tellsWhoOwnsTheAccount() throws Exception {
        UUID accountId = openAccount("100.00");

        mockMvc.perform(get("/internal/accounts/{id}", accountId).header("X-Internal-Auth", "test-secret"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(accountId.toString()))
                .andExpect(jsonPath("$.ownerId").value(TEST_USER.toString()))
                .andExpect(jsonPath("$.status").value("ACTIVE"));
        mockMvc.perform(get("/internal/accounts/{id}", UUID.randomUUID()).header("X-Internal-Auth", "test-secret"))
                .andExpect(status().isNotFound());
    }

    private void assertBalance(UUID accountId, double expected) throws Exception {
        mockMvc.perform(asTestUser(get("/api/accounts/{id}", accountId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.balance").value(expected));
    }

    /** Every account of these tests belongs to one user; the headers are what the API gateway adds. */
    private static final UUID TEST_USER = UUID.randomUUID();

    private static MockHttpServletRequestBuilder asTestUser(MockHttpServletRequestBuilder request) {
        return request
                .header("X-Internal-Auth", "test-secret") // same value as src/test/resources/application.properties
                .header("X-User-Id", TEST_USER.toString())
                .header("X-User-Roles", "customer");
    }
}
