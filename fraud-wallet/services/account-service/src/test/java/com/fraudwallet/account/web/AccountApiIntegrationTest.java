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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/**
 * Integration test: the real application (gateway filter, controller, validation, service, JPA,
 * Flyway migrations) against a real PostgreSQL started in Docker for the duration of the test.
 * Requests carry the headers the API gateway would add. Docker must be running.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class AccountApiIntegrationTest {

    private static final String SECRET = "test-secret"; // same value as src/test/resources/application.properties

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
        UUID user = UUID.randomUUID();

        MvcResult created = mockMvc.perform(as(user, post("/api/accounts")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"initialDeposit\": 250.50}")))
                .andExpect(status().isCreated())
                .andExpect(header().exists("Location"))
                .andExpect(jsonPath("$.ownerId").value(user.toString()))
                .andExpect(jsonPath("$.accountNumber").value(matchesPattern("FW\\d{12}")))
                .andExpect(jsonPath("$.currency").value("EUR"))
                .andExpect(jsonPath("$.balance").value(250.5))
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andReturn();

        URI location = URI.create(created.getResponse().getHeader("Location"));

        mockMvc.perform(as(user, get(location)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ownerId").value(user.toString()))
                .andExpect(jsonPath("$.balance").value(250.5))
                .andExpect(jsonPath("$.createdAt").exists());
    }

    @Test
    void createWithoutDeposit_startsAtZero() throws Exception {
        mockMvc.perform(as(UUID.randomUUID(), post("/api/accounts")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.balance").value(0.0));
    }

    @Test
    void theClientCannotChooseTheOwner() throws Exception {
        // The owner is the logged-in user. A body that names another owner is refused.
        String body = "{\"ownerId\": \"" + UUID.randomUUID() + "\", \"initialDeposit\": 10}";

        mockMvc.perform(as(UUID.randomUUID(), post("/api/accounts")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body)))
                .andExpect(status().isBadRequest());
    }

    @ParameterizedTest
    @ValueSource(strings = {"-5", "10.005", "1000000.01"})
    void invalidDeposit_isRejected(String deposit) throws Exception {
        mockMvc.perform(as(UUID.randomUUID(), post("/api/accounts")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"initialDeposit\": " + deposit + "}")))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.errors.initialDeposit").exists());
    }

    @Test
    void unknownJsonFields_areRejected_soTheBalanceCannotBeSetDirectly() throws Exception {
        // Mass-assignment attempt: the client tries to choose its own balance and status.
        String body = "{\"balance\": 999999, \"status\": \"ACTIVE\"}";

        mockMvc.perform(as(UUID.randomUUID(), post("/api/accounts")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body)))
                .andExpect(status().isBadRequest());
    }

    @Test
    void malformedJson_returns400WithoutLeakingInternals() throws Exception {
        mockMvc.perform(as(UUID.randomUUID(), post("/api/accounts")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{not json")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.trace").doesNotExist())
                .andExpect(jsonPath("$.exception").doesNotExist());
    }

    @Test
    void unknownAccount_returns404WithoutLeakingInternals() throws Exception {
        mockMvc.perform(as(UUID.randomUUID(), get("/api/accounts/{id}", UUID.randomUUID())))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Account not found"))
                .andExpect(jsonPath("$.trace").doesNotExist())
                .andExpect(jsonPath("$.exception").doesNotExist());
    }

    @Test
    void malformedAccountId_returns400() throws Exception {
        mockMvc.perform(as(UUID.randomUUID(), get("/api/accounts/not-a-uuid")))
                .andExpect(status().isBadRequest());
    }

    @Test
    void listMine_returnsOnlyTheCallersAccounts() throws Exception {
        UUID alice = UUID.randomUUID();
        UUID bob = UUID.randomUUID();
        createAccount(alice, "10.00");
        createAccount(alice, "20.00");
        createAccount(bob, "30.00");

        mockMvc.perform(as(alice, get("/api/accounts")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[0].ownerId").value(alice.toString()))
                .andExpect(jsonPath("$[1].ownerId").value(alice.toString()));
    }

    @Test
    void someoneElsesAccount_looksLikeItDoesNotExist() throws Exception {
        UUID alice = UUID.randomUUID();
        UUID bob = UUID.randomUUID();
        String accountId = createAccount(alice, "10.00");

        mockMvc.perform(as(alice, get("/api/accounts/{id}", accountId)))
                .andExpect(status().isOk());

        // Bob asks for Alice's account: the same 404 as for an id that does not exist.
        mockMvc.perform(as(bob, get("/api/accounts/{id}", accountId)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.title").value("Account not found"));
    }

    @Test
    void aRequestWithoutTheGatewaySecret_isRejected() throws Exception {
        mockMvc.perform(get("/api/accounts")
                        .header("X-User-Id", UUID.randomUUID().toString()))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/api/accounts")
                        .header("X-Internal-Auth", "wrong-secret")
                        .header("X-User-Id", UUID.randomUUID().toString()))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void aRequestWithoutAValidUserId_isRejected() throws Exception {
        mockMvc.perform(get("/api/accounts")
                        .header("X-Internal-Auth", SECRET))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/api/accounts")
                        .header("X-Internal-Auth", SECRET)
                        .header("X-User-Id", "not-a-uuid"))
                .andExpect(status().isUnauthorized());
    }

    // ---- helpers -------------------------------------------------------------------------

    /** Adds the headers the API gateway adds after it has verified the user's token. */
    private static MockHttpServletRequestBuilder as(UUID user, MockHttpServletRequestBuilder request) {
        return request
                .header("X-Internal-Auth", SECRET)
                .header("X-User-Id", user.toString())
                .header("X-User-Roles", "customer");
    }

    /** Opens an account for the user and returns its id. */
    private String createAccount(UUID user, String deposit) throws Exception {
        MvcResult result = mockMvc.perform(as(user, post("/api/accounts")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"initialDeposit\": " + deposit + "}")))
                .andExpect(status().isCreated())
                .andReturn();
        return com.jayway.jsonpath.JsonPath.read(result.getResponse().getContentAsString(), "$.id");
    }
}
