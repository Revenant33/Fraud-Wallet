package com.fraudwallet.fraud.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import com.fraudwallet.fraud.domain.CaseSource;
import com.fraudwallet.fraud.domain.CaseStatus;
import com.fraudwallet.fraud.domain.FraudCase;
import com.fraudwallet.fraud.domain.FraudCaseRepository;
import com.fraudwallet.fraud.domain.TransferHistory;
import com.fraudwallet.fraud.domain.TransferHistoryRepository;
import com.fraudwallet.fraud.domain.TransferScore;
import com.fraudwallet.fraud.domain.TransferScoreRepository;
import com.fraudwallet.fraud.support.FakeModelService;

/** Scoring end to end: real database, fake model. The poller is run by hand (it is disabled in tests). */
@SpringBootTest
@Testcontainers
class ScoringServiceIntegrationTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    static final FakeModelService MODEL = new FakeModelService();

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("model.base-url", MODEL::baseUrl);
    }

    @AfterAll
    static void stopModel() {
        MODEL.close();
    }

    @Autowired
    private ScoringPoller poller;
    @Autowired
    private TransferHistoryRepository history;
    @Autowired
    private TransferScoreRepository scores;
    @Autowired
    private FraudCaseRepository cases;

    private final UUID alice = UUID.randomUUID();
    private final UUID bob = UUID.randomUUID();

    @BeforeEach
    void clean() {
        cases.deleteAll();
        scores.deleteAll();
        history.deleteAll();
        MODEL.reset();
    }

    private UUID completedTransfer(String amount) {
        UUID id = UUID.randomUUID();
        history.save(new TransferHistory(id, alice, bob, new BigDecimal(amount), Instant.now()));
        return id;
    }

    @Test
    void aLowScore_isSaved_withoutACase() {
        UUID id = completedTransfer("50.00");
        MODEL.answerWithScore(0.12);

        assertThat(poller.scorePending()).isEqualTo(1);

        TransferScore saved = scores.findById(id).orElseThrow();
        assertThat(saved.getScore()).isEqualByComparingTo("0.12");
        assertThat(saved.getModelVersion()).isEqualTo("fake-1");
        assertThat(saved.getFeatures()).contains("amount_vs_user_avg");
        assertThat(cases.existsByTransferId(id)).isFalse();
    }

    @Test
    void aHighScore_opensOneModelCase() {
        UUID id = completedTransfer("900.00");
        MODEL.answerWithScore(0.93);

        poller.scorePending();

        FraudCase opened = cases.findAll().stream().filter(c -> c.getTransferId().equals(id)).findFirst().orElseThrow();
        assertThat(opened.getSource()).isEqualTo(CaseSource.MODEL);
        assertThat(opened.getStatus()).isEqualTo(CaseStatus.OPEN);
        assertThat(opened.getScore()).isEqualByComparingTo("0.93");
    }

    @Test
    void aTransferIsNeverScoredTwice() {
        completedTransfer("50.00");
        poller.scorePending();
        poller.scorePending();

        assertThat(MODEL.calls()).isEqualTo(1);
    }

    @Test
    void whenTheModelIsDown_nothingIsLost_andTheTransfersAreScoredWhenItComesBack() {
        UUID first = completedTransfer("50.00");
        UUID second = completedTransfer("60.00");
        MODEL.goDown();

        assertThat(poller.scorePending()).isZero();
        assertThat(scores.count()).isZero();
        assertThat(MODEL.calls()).isEqualTo(1); // the round stopped at the first failure

        MODEL.comeBack();
        assertThat(poller.scorePending()).isEqualTo(2);
        assertThat(scores.existsById(first)).isTrue();
        assertThat(scores.existsById(second)).isTrue();
    }

    @Test
    void theModelReceivesTheContractShape() {
        completedTransfer("50.00");
        poller.scorePending();

        String sent = MODEL.requests().get(0);
        assertThat(sent).contains("\"schemaVersion\":1")
                .contains("\"features\":{")
                .contains("\"tx_count_1h\"")
                .contains("\"recipient_inbound_count_24h\"");
    }
}
