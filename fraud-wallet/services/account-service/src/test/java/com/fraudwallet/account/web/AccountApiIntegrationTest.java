package com.fraudwallet.account.web;

import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.matchesPattern;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.net.URI;
import java.util.UUID;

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
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/**
 * Integration test: the real application (controller, validation, service, JPA, Flyway
 * migrations) against a real PostgreSQL started in Docker for the duration of the test.
 * Docker must be running.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class AccountApiIntegrationTest {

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
    void createThenFetch_roundTripsThroughTheDatabase() throws Exception {
        UUID ownerId = UUID.randomUUID();

        MvcResult created = mockMvc.perform(post("/api/accounts")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createBody(ownerId, "250.50")))
                .andExpect(status().isCreated())
                .andExpect(header().exists("Location"))
                .andExpect(jsonPath("$.ownerId").value(ownerId.toString()))
                .andExpect(jsonPath("$.accountNumber").value(matchesPattern("FW\\d{12}")))
                .andExpect(jsonPath("$.currency").value("EUR"))
                .andExpect(jsonPath("$.balance").value(250.5))
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andReturn();

        URI location = URI.create(created.getResponse().getHeader("Location"));

        mockMvc.perform(get(location))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ownerId").value(ownerId.toString()))
                .andExpect(jsonPath("$.balance").value(250.5))
                .andExpect(jsonPath("$.createdAt").exists());
    }

    @Test
    void createWithoutDeposit_startsAtZero() throws Exception {
        mockMvc.perform(post("/api/accounts")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"ownerId\": \"" + UUID.randomUUID() + "\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.balance").value(0.0));
    }

    @Test
    void missingOwnerId_isRejectedWithFieldErrors() throws Exception {
        mockMvc.perform(post("/api/accounts")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Validation failed"))
                .andExpect(jsonPath("$.errors.ownerId").exists());
    }

    @ParameterizedTest
    @ValueSource(strings = {"-5", "10.005", "1000000.01"})
    void invalidDeposit_isRejected(String deposit) throws Exception {
        mockMvc.perform(post("/api/accounts")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createBody(UUID.randomUUID(), deposit)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.initialDeposit").exists());
    }

    @Test
    void unknownJsonFields_areRejected_soTheBalanceCannotBeSetDirectly() throws Exception {
        // Mass-assignment attempt: the client tries to choose its own balance and status.
        String body = "{\"ownerId\": \"" + UUID.randomUUID() + "\", \"balance\": 999999, \"status\": \"ACTIVE\"}";

        mockMvc.perform(post("/api/accounts")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest());
    }

    @Test
    void malformedJson_returns400WithoutLeakingInternals() throws Exception {
        mockMvc.perform(post("/api/accounts")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{not json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.trace").doesNotExist())
                .andExpect(jsonPath("$.exception").doesNotExist());
    }

    @Test
    void unknownAccount_returns404WithoutLeakingInternals() throws Exception {
        mockMvc.perform(get("/api/accounts/{id}", UUID.randomUUID()))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Account not found"))
                .andExpect(jsonPath("$.trace").doesNotExist())
                .andExpect(jsonPath("$.exception").doesNotExist());
    }

    @Test
    void malformedAccountId_returns400() throws Exception {
        mockMvc.perform(get("/api/accounts/not-a-uuid"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void listByOwner_returnsOnlyThatOwnersAccounts() throws Exception {
        UUID alice = UUID.randomUUID();
        UUID bob = UUID.randomUUID();
        createAccount(alice, "10.00");
        createAccount(alice, "20.00");
        createAccount(bob, "30.00");

        mockMvc.perform(get("/api/accounts").param("ownerId", alice.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[0].ownerId").value(alice.toString()))
                .andExpect(jsonPath("$[1].ownerId").value(alice.toString()));
    }

    @Test
    void listWithoutOwnerId_returns400() throws Exception {
        mockMvc.perform(get("/api/accounts"))
                .andExpect(status().isBadRequest());
    }

    private void createAccount(UUID ownerId, String deposit) throws Exception {
        mockMvc.perform(post("/api/accounts")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createBody(ownerId, deposit)))
                .andExpect(status().isCreated());
    }

    private static String createBody(UUID ownerId, String deposit) {
        return "{\"ownerId\": \"" + ownerId + "\", \"initialDeposit\": " + deposit + "}";
    }
}
