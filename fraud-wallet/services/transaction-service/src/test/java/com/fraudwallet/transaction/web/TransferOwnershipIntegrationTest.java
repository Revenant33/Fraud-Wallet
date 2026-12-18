package com.fraudwallet.transaction.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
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
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import com.fraudwallet.transaction.support.FakeAccountService;
import com.fraudwallet.transaction.support.FakeAccountService.FakeResponse;
import com.jayway.jsonpath.JsonPath;

import io.github.resilience4j.circuitbreaker.CircuitBreaker;

/** Who may do what: ownership checks, per-user idempotency keys, and behaviour when ownership cannot be checked. */
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class TransferOwnershipIntegrationTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    private static final FakeAccountService ACCOUNTS = new FakeAccountService();

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("accounts.base-url", ACCOUNTS::baseUrl);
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

    private final UUID alice = UUID.randomUUID();
    private final UUID bob = UUID.randomUUID();
    private final UUID aliceAccount = UUID.randomUUID();
    private final UUID bobAccount = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        ACCOUNTS.reset();
        ACCOUNTS.defaultOwner(null); // unregistered accounts do not exist
        ACCOUNTS.registerOwner(aliceAccount, alice);
        ACCOUNTS.registerOwner(bobAccount, bob);
        accountsCircuitBreaker.reset();
    }

    private MockHttpServletRequestBuilder as(UUID user, MockHttpServletRequestBuilder request) {
        return request.header("X-Internal-Auth", "test-secret").header("X-User-Id", user.toString());
    }

    private MockHttpServletRequestBuilder send(UUID user, String key, UUID from, UUID to) {
        return as(user, post("/api/transfers"))
                .header("Idempotency-Key", key)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"fromAccountId\":\"" + from + "\",\"toAccountId\":\"" + to + "\",\"amount\":10.00}");
    }

    @Test
    void ownerCanTransfer_andNothingMovesForSomeoneElse() throws Exception {
        mockMvc.perform(send(alice, "k1", aliceAccount, bobAccount)).andExpect(status().isCreated());

        int callsBefore = ACCOUNTS.calls().size();
        mockMvc.perform(send(bob, "k2", aliceAccount, bobAccount)).andExpect(status().isNotFound());
        assertThat(ACCOUNTS.calls()).hasSize(callsBefore); // nothing debited
    }

    @Test
    void sourceAccountThatDoesNotExist_looksTheSameAsSomeoneElsesAccount() throws Exception {
        mockMvc.perform(send(alice, "k3", UUID.randomUUID(), bobAccount))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail").value("No account matches the given identifier."));
    }

    @Test
    void theSameKeyFromTwoUsers_makesTwoDifferentTransfers() throws Exception {
        MvcResult a = mockMvc.perform(send(alice, "same-key", aliceAccount, bobAccount))
                .andExpect(status().isCreated()).andReturn();
        MvcResult b = mockMvc.perform(send(bob, "same-key", bobAccount, aliceAccount))
                .andExpect(status().isCreated()).andReturn();

        String idA = JsonPath.read(a.getResponse().getContentAsString(), "$.id");
        String idB = JsonPath.read(b.getResponse().getContentAsString(), "$.id");
        assertThat(idA).isNotEqualTo(idB);
    }

    @Test
    void aTransferIsVisibleToBothSides_butNotToStrangers() throws Exception {
        MvcResult created = mockMvc.perform(send(alice, "k4", aliceAccount, bobAccount)).andReturn();
        String id = JsonPath.read(created.getResponse().getContentAsString(), "$.id");

        mockMvc.perform(as(alice, get("/api/transfers/{id}", id))).andExpect(status().isOk());
        mockMvc.perform(as(bob, get("/api/transfers/{id}", id))).andExpect(status().isOk());
        mockMvc.perform(as(UUID.randomUUID(), get("/api/transfers/{id}", id))).andExpect(status().isNotFound());
    }

    @Test
    void historyOfSomeoneElsesAccount_is404() throws Exception {
        mockMvc.perform(as(alice, get("/api/transfers")).param("accountId", aliceAccount.toString()))
                .andExpect(status().isOk());
        mockMvc.perform(as(bob, get("/api/transfers")).param("accountId", aliceAccount.toString()))
                .andExpect(status().isNotFound());
    }

    @Test
    void ifOwnershipCannotBeChecked_andTheAccountIsNew_theAnswerIs503() throws Exception {
        ACCOUNTS.failLookups(503);
        UUID fresh = UUID.randomUUID();
        ACCOUNTS.registerOwner(fresh, alice);

        mockMvc.perform(send(alice, "k5", fresh, bobAccount)).andExpect(status().isServiceUnavailable());
        assertThat(ACCOUNTS.calls()).isEmpty();
    }

    @Test
    void aKnownAccount_stillStartsATransfer_whileAccountServiceIsDown() throws Exception {
        mockMvc.perform(send(alice, "k6", aliceAccount, bobAccount)).andExpect(status().isCreated()); // owner remembered

        ACCOUNTS.failLookups(503);
        ACCOUNTS.alwaysAnswer(FakeResponse.unavailable());
        accountsCircuitBreaker.reset();

        mockMvc.perform(send(alice, "k7", aliceAccount, bobAccount))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("PENDING"));
    }
}
