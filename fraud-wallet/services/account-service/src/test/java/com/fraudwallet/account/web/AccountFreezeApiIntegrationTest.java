package com.fraudwallet.account.web;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;

import org.junit.jupiter.api.Test;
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
 * Freezing and unfreezing an account through the internal API, against a real PostgreSQL.
 * Docker must be running.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class AccountFreezeApiIntegrationTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }

    private static final String SECRET = "test-secret"; // same value as src/test/resources/application.properties
    private static final UUID TEST_USER = UUID.randomUUID();

    @Autowired
    private MockMvc mockMvc;

    @Test
    void aFrozenAccount_cannotPay_butCanStillReceive() throws Exception {
        UUID accountId = openAccount("100.00");

        internal("freeze", accountId).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("FROZEN"));

        move("debit", accountId, "10.00").andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ACCOUNT_NOT_ACTIVE"));
        move("credit", accountId, "10.00").andExpect(status().isOk()); // a refund must always be possible
    }

    @Test
    void freezingTwice_isHarmless() throws Exception {
        UUID accountId = openAccount("100.00");

        internal("freeze", accountId).andExpect(status().isOk());
        internal("freeze", accountId).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("FROZEN"));
    }

    @Test
    void unfreeze_givesBackTheRightToPay() throws Exception {
        UUID accountId = openAccount("100.00");
        internal("freeze", accountId).andExpect(status().isOk());

        internal("unfreeze", accountId).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACTIVE"));

        move("debit", accountId, "10.00").andExpect(status().isOk());
    }

    @Test
    void anUnknownAccount_is404() throws Exception {
        internal("freeze", UUID.randomUUID()).andExpect(status().isNotFound());
        internal("unfreeze", UUID.randomUUID()).andExpect(status().isNotFound());
    }

    @Test
    void withoutTheSecret_nothingHappens() throws Exception {
        UUID accountId = openAccount("100.00");

        mockMvc.perform(post("/internal/accounts/{id}/freeze", accountId))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post("/internal/accounts/{id}/freeze", accountId).header("X-Internal-Auth", "wrong"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/internal/accounts/{id}", accountId).header("X-Internal-Auth", SECRET))
                .andExpect(jsonPath("$.status").value("ACTIVE"));
    }

    @Test
    void customersCannotFreezeAccountsThroughThePublicApi() throws Exception {
        UUID accountId = openAccount("100.00");

        // The gateway never routes /internal, and there is no public freeze endpoint at all.
        mockMvc.perform(asTestUser(post("/api/accounts/{id}/freeze", accountId)))
                .andExpect(status().is4xxClientError());
        mockMvc.perform(get("/internal/accounts/{id}", accountId).header("X-Internal-Auth", SECRET))
                .andExpect(jsonPath("$.status").value("ACTIVE"));
    }

    // ---- helpers ----------------------------------------------------------------------------

    private ResultActions internal(String action, UUID accountId) throws Exception {
        return mockMvc.perform(post("/internal/accounts/{id}/{action}", accountId, action)
                .header("X-Internal-Auth", SECRET));
    }

    private ResultActions move(String direction, UUID accountId, String amount) throws Exception {
        return mockMvc.perform(post("/internal/accounts/{id}/{direction}", accountId, direction)
                .header("X-Internal-Auth", SECRET)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"operationId\": \"" + UUID.randomUUID() + "\", \"amount\": " + amount + "}"));
    }

    private UUID openAccount(String deposit) throws Exception {
        MvcResult result = mockMvc.perform(asTestUser(post("/api/accounts")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"initialDeposit\": " + deposit + "}")))
                .andExpect(status().isCreated())
                .andReturn();
        return UUID.fromString(JsonPath.read(result.getResponse().getContentAsString(), "$.id"));
    }

    private static MockHttpServletRequestBuilder asTestUser(MockHttpServletRequestBuilder request) {
        return request.header("X-Internal-Auth", SECRET)
                .header("X-User-Id", TEST_USER.toString())
                .header("X-User-Roles", "customer");
    }
}
