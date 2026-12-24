package com.fraudwallet.transaction.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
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
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import com.fraudwallet.transaction.domain.OutboxEvent;
import com.fraudwallet.transaction.domain.OutboxEventRepository;
import com.fraudwallet.transaction.service.OutboxPoller;
import com.fraudwallet.transaction.support.FakeAccountService;
import com.fraudwallet.transaction.support.FakeFraudService;
import com.jayway.jsonpath.JsonPath;

import io.github.resilience4j.circuitbreaker.CircuitBreaker;

/**
 * The outbox end to end: a completed transfer leaves exactly one event, other outcomes leave none,
 * and the poller delivers events, retrying while fraud-service is down. Real PostgreSQL, fake
 * account-service and fake fraud-service. Docker must be running.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class TransferOutboxIntegrationTest {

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
        // outbox.enabled stays false: the test runs the poller itself, so nothing happens behind its back.
    }

    @AfterAll
    static void stop() {
        ACCOUNTS.close();
        FRAUD.close();
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private OutboxEventRepository outbox;

    @Autowired
    private OutboxPoller poller;

    @Autowired
    private CircuitBreaker fraudCircuitBreaker;

    @BeforeEach
    void setUp() {
        ACCOUNTS.reset();
        FRAUD.reset();
        fraudCircuitBreaker.reset();
        outbox.deleteAll(); // every test starts with an empty outbox
    }

    private UUID transfer(String key) throws Exception {
        String body = "{\"fromAccountId\":\"" + UUID.randomUUID() + "\",\"toAccountId\":\"" + UUID.randomUUID()
                + "\",\"amount\":75.00}";
        String json = mockMvc.perform(post("/api/transfers").header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return UUID.fromString(JsonPath.read(json, "$.id"));
    }

    @Test
    void aCompletedTransfer_leavesExactlyOneUndeliveredEvent() throws Exception {
        UUID id = transfer("o1");

        List<OutboxEvent> events = outbox.findByTransferId(id);

        assertThat(events).hasSize(1);
        assertThat(events.get(0).getEventType()).isEqualTo("TRANSFER_COMPLETED");
        assertThat(events.get(0).getDeliveredAt()).isNull();
        assertThat(events.get(0).getPayload()).contains(id.toString()).contains("\"amount\":75.00");
    }

    @Test
    void aHeldOrBlockedTransfer_leavesNoEvent() throws Exception {
        FRAUD.answer("HOLD");
        UUID held = transfer("o2");
        FRAUD.answer("BLOCK");
        UUID blocked = transfer("o3");

        assertThat(outbox.findByTransferId(held)).isEmpty();
        assertThat(outbox.findByTransferId(blocked)).isEmpty();
    }

    @Test
    void aTransferThatFailedBeforeCompleting_leavesNoEvent() throws Exception {
        ACCOUNTS.alwaysAnswer(FakeAccountService.FakeResponse.rejected(409, "INSUFFICIENT_FUNDS"));

        UUID id = transfer("o4");

        assertThat(outbox.findByTransferId(id)).isEmpty();
    }

    @Test
    void thePollerDeliversTheEvent_andMarksItDelivered() throws Exception {
        UUID id = transfer("o5");

        poller.deliverPending();

        assertThat(outbox.findByTransferId(id).get(0).getDeliveredAt()).isNotNull();
        assertThat(FRAUD.events()).anyMatch(payload -> payload.contains(id.toString()));
    }

    @Test
    void whileFraudServiceIsDown_theEventWaits_andIsDeliveredLater() throws Exception {
        UUID id = transfer("o6");
        FRAUD.answerEvents(503);

        poller.deliverPending();
        OutboxEvent waiting = outbox.findByTransferId(id).get(0);
        assertThat(waiting.getDeliveredAt()).isNull();
        assertThat(waiting.getAttempts()).isGreaterThanOrEqualTo(1);
        assertThat(waiting.getLastError()).isNotBlank();

        FRAUD.answerEvents(200);
        poller.deliverPending();

        assertThat(outbox.findByTransferId(id).get(0).getDeliveredAt()).isNotNull();
        assertThat(FRAUD.events()).anyMatch(payload -> payload.contains(id.toString()));
    }

    @Test
    void anEventIsNotSentAgainOnceDelivered() throws Exception {
        UUID id = transfer("o7");
        poller.deliverPending();
        int sent = (int) FRAUD.events().stream().filter(p -> p.contains(id.toString())).count();

        poller.deliverPending();

        assertThat(FRAUD.events().stream().filter(p -> p.contains(id.toString())).count()).isEqualTo(sent);
    }
}
