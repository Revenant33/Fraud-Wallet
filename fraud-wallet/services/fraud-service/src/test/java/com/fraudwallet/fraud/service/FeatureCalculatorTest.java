package com.fraudwallet.fraud.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fraudwallet.fraud.domain.TransferHistory;
import com.fraudwallet.fraud.domain.TransferHistoryRepository;
import com.fraudwallet.fraud.domain.TransferScoreRepository;

/**
 * The Java feature code must give the same numbers as the Python reference, on the SAME worked
 * cases (ml/tests/feature_vectors.json, shared with the AI colleague). If this test fails, Java and
 * Python disagree about a definition in docs/ml/CONTRACT.md, and the model would be fed the wrong thing.
 */
@SpringBootTest
@Testcontainers
class FeatureCalculatorTest {

    private static final Path VECTORS = Path.of("..", "..", "ml", "tests", "feature_vectors.json");

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }

    @Autowired
    private FeatureCalculator calculator;
    @Autowired
    private TransferHistoryRepository history;
    @Autowired
    private TransferScoreRepository scores;

    @BeforeEach
    void emptyTables() {
        scores.deleteAll();
        history.deleteAll();
    }

    static Stream<JsonNode> cases() throws IOException {
        JsonNode root = new ObjectMapper().readTree(Files.readString(VECTORS));
        List<JsonNode> all = new ArrayList<>();
        root.get("cases").forEach(all::add);
        return all.stream();
    }

    /** "alice" is not a UUID: the same name always becomes the same UUID. */
    private static UUID account(String name) {
        return UUID.nameUUIDFromBytes(("account:" + name).getBytes());
    }

    private TransferHistory row(JsonNode transfer) {
        return new TransferHistory(UUID.randomUUID(), account(transfer.get("sender").asText()),
                account(transfer.get("recipient").asText()), new BigDecimal(transfer.get("amount").asText()),
                Instant.parse(transfer.get("timestamp").asText()));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("cases")
    void reproducesTheSharedVector(JsonNode testCase) {
        testCase.get("history").forEach(h -> history.save(row(h)));
        TransferHistory current = history.save(row(testCase.get("current"))); // the transfer itself is in the history too

        Features actual = calculator.compute(current);
        JsonNode expected = testCase.get("expected");

        assertThat(actual.amount()).isEqualByComparingTo(new BigDecimal(expected.get("amount").asText()));
        assertThat(actual.amountVsUserAvg()).isEqualByComparingTo(new BigDecimal(expected.get("amount_vs_user_avg").asText()));
        assertThat(actual.txCount1h()).isEqualTo(expected.get("tx_count_1h").asLong());
        assertThat(actual.txCount24h()).isEqualTo(expected.get("tx_count_24h").asLong());
        assertThat(actual.amountSum24h()).isEqualByComparingTo(new BigDecimal(expected.get("amount_sum_24h").asText()));
        assertThat(actual.isNewRecipient()).isEqualTo(expected.get("is_new_recipient").asInt());
        assertThat(actual.isFirstTransfer()).isEqualTo(expected.get("is_first_transfer").asInt());
        assertThat(actual.hourOfDay()).isEqualTo(expected.get("hour_of_day").asInt());
        assertThat(actual.recipientInboundCount24h()).isEqualTo(expected.get("recipient_inbound_count_24h").asLong());
    }
}
