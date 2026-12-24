package com.fraudwallet.fraud.web;

import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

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

import com.fraudwallet.fraud.domain.TransferHistory;
import com.fraudwallet.fraud.domain.TransferHistoryRepository;

/** POST /internal/check end to end: real rules, real history in PostgreSQL, real JSON. Docker must be running. */
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class CheckApiIntegrationTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private TransferHistoryRepository history;

    private MockHttpServletRequestBuilder check(String json) {
        return post("/internal/check")
                .header("X-Internal-Auth", "test-secret")
                .contentType(MediaType.APPLICATION_JSON)
                .content(json);
    }

    private static String body(UUID from, UUID to, String amount) {
        return "{\"fromAccountId\":\"" + from + "\",\"toAccountId\":\"" + to + "\",\"amount\":" + amount + "}";
    }

    private void remember(UUID from, UUID to, String amount, Instant when) {
        history.save(new TransferHistory(UUID.randomUUID(), from, to, new BigDecimal(amount), when));
    }

    @Test
    void anOrdinaryTransfer_isAllowed() throws Exception {
        UUID from = UUID.randomUUID();
        UUID to = UUID.randomUUID();
        remember(from, to, "20.00", Instant.now().minusSeconds(86_400)); // a known recipient

        mockMvc.perform(check(body(from, to, "50.00")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.decision").value("ALLOW"))
                .andExpect(jsonPath("$.rules", hasSize(0)));
    }

    @Test
    void aHugeAmount_isBlocked_andTheReasonIsReported() throws Exception {
        mockMvc.perform(check(body(UUID.randomUUID(), UUID.randomUUID(), "50000.00")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.decision").value("BLOCK"))
                .andExpect(jsonPath("$.rules[*].code", hasItem("AMOUNT_OVER_BLOCK_LIMIT")));
    }

    @Test
    void aBurstOfRecentTransfers_isHeld_butOldOnesDoNotCount() throws Exception {
        UUID from = UUID.randomUUID();
        UUID to = UUID.randomUUID();
        for (int i = 0; i < 5; i++) {
            remember(from, to, "5.00", Instant.now().minusSeconds(60)); // 5 in the last minutes
        }

        mockMvc.perform(check(body(from, to, "5.00")))
                .andExpect(jsonPath("$.decision").value("HOLD"))
                .andExpect(jsonPath("$.rules[*].code", hasItem("VELOCITY")));

        UUID calmFrom = UUID.randomUUID();
        for (int i = 0; i < 5; i++) {
            remember(calmFrom, to, "5.00", Instant.now().minusSeconds(3 * 3600)); // 3 hours ago
        }
        mockMvc.perform(check(body(calmFrom, to, "5.00")))
                .andExpect(jsonPath("$.decision").value("ALLOW"));
    }

    @Test
    void aLargeTransferToANewRecipient_isHeld_untilTheyHaveAHistory() throws Exception {
        UUID from = UUID.randomUUID();
        UUID to = UUID.randomUUID();

        mockMvc.perform(check(body(from, to, "800.00")))
                .andExpect(jsonPath("$.decision").value("HOLD"))
                .andExpect(jsonPath("$.rules[*].code", hasItem("LARGE_TRANSFER_TO_NEW_RECIPIENT")));

        remember(from, to, "10.00", Instant.now().minusSeconds(7200));
        mockMvc.perform(check(body(from, to, "800.00")))
                .andExpect(jsonPath("$.decision").value("ALLOW"));
    }

    @Test
    void withoutTheSecret_isRefused() throws Exception {
        mockMvc.perform(post("/internal/check").contentType(MediaType.APPLICATION_JSON)
                        .content(body(UUID.randomUUID(), UUID.randomUUID(), "10.00")))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void badInput_is400() throws Exception {
        UUID id = UUID.randomUUID();
        mockMvc.perform(check(body(id, UUID.randomUUID(), "-5"))).andExpect(status().isBadRequest());
        mockMvc.perform(check(body(id, UUID.randomUUID(), "0"))).andExpect(status().isBadRequest());
        mockMvc.perform(check(body(id, id, "10.00"))).andExpect(status().isBadRequest());
        mockMvc.perform(check("{\"fromAccountId\":\"" + id + "\"}")).andExpect(status().isBadRequest());
        mockMvc.perform(check(body(id, UUID.randomUUID(), "10.00").replace("}", ",\"decision\":\"ALLOW\"}")))
                .andExpect(status().isBadRequest()); // unknown field refused
    }
}
