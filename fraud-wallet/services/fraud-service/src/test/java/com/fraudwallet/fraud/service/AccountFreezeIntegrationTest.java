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

import com.fraudwallet.fraud.domain.CaseStatus;
import com.fraudwallet.fraud.domain.FraudCase;
import com.fraudwallet.fraud.domain.FraudCaseRepository;
import com.fraudwallet.fraud.domain.TransferHistory;
import com.fraudwallet.fraud.domain.TransferHistoryRepository;
import com.fraudwallet.fraud.domain.TransferScoreRepository;
import com.fraudwallet.fraud.support.FakeAccountService;
import com.fraudwallet.fraud.support.FakeModelService;

/**
 * Account freezing, end to end: real database, fake model, fake account-service.
 * Docker must be running.
 */
@SpringBootTest
@Testcontainers
class AccountFreezeIntegrationTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    static final FakeModelService MODEL = new FakeModelService();
    static final FakeAccountService ACCOUNTS = new FakeAccountService();

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("model.base-url", MODEL::baseUrl);
        registry.add("accounts.base-url", ACCOUNTS::baseUrl);
    }

    @AfterAll
    static void stop() {
        MODEL.close();
        ACCOUNTS.close();
    }

    @Autowired
    private ScoringPoller poller;
    @Autowired
    private ReviewService review;
    @Autowired
    private TransferHistoryRepository history;
    @Autowired
    private TransferScoreRepository scores;
    @Autowired
    private FraudCaseRepository cases;

    private final UUID sender = UUID.randomUUID();
    private final UUID recipient = UUID.randomUUID();
    private final UUID analyst = UUID.randomUUID();

    @BeforeEach
    void clean() {
        cases.deleteAll();
        scores.deleteAll();
        history.deleteAll();
        MODEL.reset();
        ACCOUNTS.reset();
    }

    private UUID completedTransfer() {
        UUID id = UUID.randomUUID();
        history.save(new TransferHistory(id, sender, recipient, new BigDecimal("900.00"), Instant.now()));
        return id;
    }

    private UUID modelCase(UUID transferId, String score) {
        return cases.save(FraudCase.fromModel(transferId, new BigDecimal(score), "test", Instant.now())).getId();
    }

    private String freezePath(UUID account) {
        return "/internal/accounts/" + account + "/freeze";
    }

    private String unfreezePath(UUID account) {
        return "/internal/accounts/" + account + "/unfreeze";
    }

    // ---- at scoring time --------------------------------------------------------------------

    @Test
    void aVeryHighScore_freezesTheSender_notTheRecipient() {
        completedTransfer();
        MODEL.answerWithScore(0.97);

        poller.scorePending();

        assertThat(ACCOUNTS.paths()).containsExactly(freezePath(sender));
        assertThat(ACCOUNTS.calls().get(0).secretHeader()).isEqualTo("test-secret");
    }

    @Test
    void aHighButNotVeryHighScore_opensACase_withoutFreezing() {
        completedTransfer();
        MODEL.answerWithScore(0.90);

        poller.scorePending();

        assertThat(cases.count()).isEqualTo(1);
        assertThat(ACCOUNTS.calls()).isEmpty();
    }

    @Test
    void theFreezeThresholdItself_freezes() {
        completedTransfer();
        MODEL.answerWithScore(0.95);

        poller.scorePending();

        assertThat(ACCOUNTS.paths()).containsExactly(freezePath(sender));
    }

    @Test
    void ifAccountServiceIsDown_theScoreAndTheCaseAreStillSaved() {
        UUID transferId = completedTransfer();
        MODEL.answerWithScore(0.97);
        ACCOUNTS.answerWith(503);

        assertThat(poller.scorePending()).isEqualTo(1);

        assertThat(scores.existsById(transferId)).isTrue();
        assertThat(cases.existsByTransferId(transferId)).isTrue();
        assertThat(ACCOUNTS.calls()).hasSize(1); // we tried, and carried on
    }

    // ---- at decision time -------------------------------------------------------------------

    @Test
    void dismissingAVeryHighCase_unfreezesTheSender() {
        UUID transferId = completedTransfer();
        UUID caseId = modelCase(transferId, "0.97");

        FraudCase decided = review.decide(caseId, true, analyst);

        assertThat(decided.getStatus()).isEqualTo(CaseStatus.DISMISSED);
        assertThat(ACCOUNTS.paths()).containsExactly(unfreezePath(sender));
    }

    @Test
    void dismissingAnOrdinaryHighCase_touchesNoAccount() {
        UUID caseId = modelCase(completedTransfer(), "0.85"); // never frozen, so nothing to undo

        review.decide(caseId, true, analyst);

        assertThat(ACCOUNTS.calls()).isEmpty();
    }

    @Test
    void confirmingFraud_freezesTheSenderAndTheRecipient() {
        UUID caseId = modelCase(completedTransfer(), "0.85");

        FraudCase decided = review.decide(caseId, false, analyst);

        assertThat(decided.getStatus()).isEqualTo(CaseStatus.CONFIRMED_FRAUD);
        assertThat(ACCOUNTS.paths()).containsExactlyInAnyOrder(freezePath(sender), freezePath(recipient));
    }

    @Test
    void anUnknownTransfer_isDecidedWithoutAnyAccountCall() {
        UUID caseId = modelCase(UUID.randomUUID(), "0.97"); // no history row

        FraudCase decided = review.decide(caseId, false, analyst);

        assertThat(decided.getStatus()).isEqualTo(CaseStatus.CONFIRMED_FRAUD);
        assertThat(ACCOUNTS.calls()).isEmpty();
    }

    @Test
    void ifAccountServiceIsDown_theAnalystsDecisionIsStillRecorded() {
        UUID caseId = modelCase(completedTransfer(), "0.97");
        ACCOUNTS.answerWith(503);

        FraudCase decided = review.decide(caseId, false, analyst);

        assertThat(decided.getStatus()).isEqualTo(CaseStatus.CONFIRMED_FRAUD);
    }
}
