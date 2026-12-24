package com.fraudwallet.fraud.web;

import static org.hamcrest.Matchers.hasItem;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.assertj.core.api.Assertions.assertThat;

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

/** The event receiver end to end, against a real PostgreSQL. Docker must be running. */
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class EventApiIntegrationTest {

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

    private static String event(UUID id, UUID from, UUID to, String amount, Instant at) {
        return "{\"schemaVersion\":1,\"transferId\":\"" + id + "\",\"fromAccountId\":\"" + from
                + "\",\"toAccountId\":\"" + to + "\",\"amount\":" + amount + ",\"occurredAt\":\"" + at + "\"}";
    }

    private MockHttpServletRequestBuilder send(String json) {
        return post("/internal/events/transfer-completed")
                .header("X-Internal-Auth", "test-secret")
                .contentType(MediaType.APPLICATION_JSON)
                .content(json);
    }

    @Test
    void aNewEvent_isStored() throws Exception {
        UUID id = UUID.randomUUID();
        UUID from = UUID.randomUUID();
        UUID to = UUID.randomUUID();
        Instant at = Instant.parse("2026-12-24T10:00:02.123456Z");

        mockMvc.perform(send(event(id, from, to, "12.50", at)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.stored").value(true));

        TransferHistory stored = history.findById(id).orElseThrow();
        assertThat(stored.getFromAccountId()).isEqualTo(from);
        assertThat(stored.getToAccountId()).isEqualTo(to);
        assertThat(stored.getAmount()).isEqualByComparingTo(new BigDecimal("12.50"));
        assertThat(stored.getOccurredAt()).isEqualTo(at);
    }

    @Test
    void theSameEventTwice_isStoredOnce_andTheSecondIsAnsweredOk() throws Exception {
        UUID id = UUID.randomUUID();
        String json = event(id, UUID.randomUUID(), UUID.randomUUID(), "5.00", Instant.now());

        mockMvc.perform(send(json)).andExpect(jsonPath("$.stored").value(true));
        mockMvc.perform(send(json)).andExpect(status().isOk()).andExpect(jsonPath("$.stored").value(false));

        assertThat(history.findAll().stream().filter(t -> t.getTransferId().equals(id))).hasSize(1);
    }

    @Test
    void aReplayedEventWithDifferentData_doesNotChangeWhatIsStored() throws Exception {
        UUID id = UUID.randomUUID();
        UUID from = UUID.randomUUID();
        mockMvc.perform(send(event(id, from, UUID.randomUUID(), "5.00", Instant.now())));

        mockMvc.perform(send(event(id, UUID.randomUUID(), UUID.randomUUID(), "9999.00", Instant.now())))
                .andExpect(jsonPath("$.stored").value(false));

        TransferHistory stored = history.findById(id).orElseThrow();
        assertThat(stored.getFromAccountId()).isEqualTo(from);
        assertThat(stored.getAmount()).isEqualByComparingTo("5.00");
    }

    @Test
    void withoutTheSecret_isRefused() throws Exception {
        mockMvc.perform(post("/internal/events/transfer-completed").contentType(MediaType.APPLICATION_JSON)
                        .content(event(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), "5.00", Instant.now())))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void badEvents_are400() throws Exception {
        UUID id = UUID.randomUUID();
        UUID a = UUID.randomUUID();
        UUID b = UUID.randomUUID();
        String good = event(id, a, b, "5.00", Instant.now());

        mockMvc.perform(send(good.replace("\"schemaVersion\":1", "\"schemaVersion\":2"))).andExpect(status().isBadRequest());
        mockMvc.perform(send(event(id, a, a, "5.00", Instant.now()))).andExpect(status().isBadRequest());
        mockMvc.perform(send(event(id, a, b, "0", Instant.now()))).andExpect(status().isBadRequest());
        mockMvc.perform(send(event(id, a, b, "-5", Instant.now()))).andExpect(status().isBadRequest());
        mockMvc.perform(send(good.replace("}", ",\"extra\":1}"))).andExpect(status().isBadRequest());
        mockMvc.perform(send("{\"schemaVersion\":1}")).andExpect(status().isBadRequest());
        mockMvc.perform(send("not json")).andExpect(status().isBadRequest());

        assertThat(history.findById(id)).isEmpty();
    }

    @Test
    void receivedEvents_feedTheRules_aBurstMakesTheNextCheckHeld() throws Exception {
        UUID from = UUID.randomUUID();
        UUID to = UUID.randomUUID();
        for (int i = 0; i < 5; i++) {
            mockMvc.perform(send(event(UUID.randomUUID(), from, to, "5.00", Instant.now().minusSeconds(30))))
                    .andExpect(jsonPath("$.stored").value(true));
        }

        mockMvc.perform(post("/internal/check").header("X-Internal-Auth", "test-secret")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fromAccountId\":\"" + from + "\",\"toAccountId\":\"" + to + "\",\"amount\":5.00}"))
                .andExpect(jsonPath("$.decision").value("HOLD"))
                .andExpect(jsonPath("$.rules[*].code", hasItem("VELOCITY")));
    }
}
