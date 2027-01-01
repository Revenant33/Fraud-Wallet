package com.fraudwallet.fraud.web;

import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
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

/**
 * The analyst dashboard's data: case history with filters and pages, analytics, and the model's offline
 * metrics. Real PostgreSQL, fake model-service. Docker must be running.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class DashboardApiIntegrationTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    private static final FakeModelService MODEL = new FakeModelService();

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("model.base-url", MODEL::baseUrl);
    }

    @AfterAll
    static void stop() {
        MODEL.close();
    }

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private FraudCaseRepository cases;
    @Autowired
    private TransferScoreRepository scores;
    @Autowired
    private TransferHistoryRepository history;

    private final UUID analyst = UUID.randomUUID();
    private final UUID otherAnalyst = UUID.randomUUID();

    @BeforeEach
    void clean() {
        cases.deleteAll();
        scores.deleteAll();
        history.deleteAll();
        MODEL.reset();
    }

    // ---- helpers ----------------------------------------------------------------------------

    private MockHttpServletRequestBuilder asAnalyst(MockHttpServletRequestBuilder request) {
        return request.header("X-Internal-Auth", "test-secret")
                .header("X-User-Id", analyst.toString()).header("X-User-Roles", "analyst");
    }

    private MockHttpServletRequestBuilder asCustomer(MockHttpServletRequestBuilder request) {
        return request.header("X-Internal-Auth", "test-secret")
                .header("X-User-Id", UUID.randomUUID().toString()).header("X-User-Roles", "customer");
    }

    private static Instant daysAgo(int days) {
        return Instant.now().minus(days, ChronoUnit.DAYS);
    }

    private static String day(int daysAgo) {
        return LocalDate.now(ZoneOffset.UTC).minusDays(daysAgo).toString();
    }

    private FraudCase rulesCase(Instant createdAt) {
        return cases.save(FraudCase.fromRules(UUID.randomUUID(), "Held by the rules (amount 3000.00).", createdAt));
    }

    private FraudCase modelCase(String score, Instant createdAt) {
        return cases.save(FraudCase.fromModel(UUID.randomUUID(), new BigDecimal(score), "Model scored " + score, createdAt));
    }

    private FraudCase decided(FraudCase c, CaseStatus outcome, UUID by) {
        cases.decideIfOpen(c.getId(), outcome, Instant.now(), by);
        return cases.findById(c.getId()).orElseThrow();
    }

    /** A completed transfer with a model score, as fraud-service stores them. */
    private void scored(String score, Instant scoredAt, String modelVersion) {
        UUID id = UUID.randomUUID();
        history.save(new TransferHistory(id, UUID.randomUUID(), UUID.randomUUID(), new BigDecimal("10.00"), scoredAt));
        scores.save(new TransferScore(id, new BigDecimal(score), modelVersion, "{}", "[]", scoredAt));
    }

    // ---- case history -----------------------------------------------------------------------

    @Test
    void withoutAStatus_everyCaseIsReturned_decidedOnesIncluded() throws Exception {
        rulesCase(daysAgo(0));
        decided(modelCase("0.90", daysAgo(1)), CaseStatus.DISMISSED, analyst);
        decided(modelCase("0.97", daysAgo(2)), CaseStatus.CONFIRMED_FRAUD, analyst);

        mockMvc.perform(asAnalyst(get("/api/review/cases")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(3))
                .andExpect(jsonPath("$.content", hasSize(3)))
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(20))
                .andExpect(jsonPath("$.totalPages").value(1));
    }

    @Test
    void filteringByStatus_andBySource() throws Exception {
        rulesCase(daysAgo(0));
        modelCase("0.85", daysAgo(0));
        decided(modelCase("0.90", daysAgo(1)), CaseStatus.DISMISSED, analyst);
        decided(rulesCase(daysAgo(1)), CaseStatus.CONFIRMED_FRAUD, analyst);

        mockMvc.perform(asAnalyst(get("/api/review/cases?status=OPEN")))
                .andExpect(jsonPath("$.totalElements").value(2));
        mockMvc.perform(asAnalyst(get("/api/review/cases?status=DISMISSED")))
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].source").value("MODEL"));
        mockMvc.perform(asAnalyst(get("/api/review/cases?source=RULES")))
                .andExpect(jsonPath("$.totalElements").value(2));
        mockMvc.perform(asAnalyst(get("/api/review/cases?status=CONFIRMED_FRAUD&source=RULES")))
                .andExpect(jsonPath("$.totalElements").value(1));
        mockMvc.perform(asAnalyst(get("/api/review/cases?status=CONFIRMED_FRAUD&source=MODEL")))
                .andExpect(jsonPath("$.totalElements").value(0));
    }

    @Test
    void filteringByDateRange_bothDaysIncluded() throws Exception {
        modelCase("0.90", daysAgo(10));
        modelCase("0.90", daysAgo(4));
        modelCase("0.90", daysAgo(0));

        mockMvc.perform(asAnalyst(get("/api/review/cases?from=" + day(5))))
                .andExpect(jsonPath("$.totalElements").value(2));
        mockMvc.perform(asAnalyst(get("/api/review/cases?to=" + day(5))))
                .andExpect(jsonPath("$.totalElements").value(1));
        mockMvc.perform(asAnalyst(get("/api/review/cases?from=" + day(5) + "&to=" + day(3))))
                .andExpect(jsonPath("$.totalElements").value(1));
        mockMvc.perform(asAnalyst(get("/api/review/cases?from=" + day(0) + "&to=" + day(0))))
                .andExpect(jsonPath("$.totalElements").value(1)); // a single day
    }

    @Test
    void pagination_newestFirstForHistory_withoutOverlap() throws Exception {
        FraudCase newest = null;
        for (int i = 4; i >= 0; i--) {
            newest = modelCase("0.90", Instant.now().minus(i, ChronoUnit.HOURS));
        }

        mockMvc.perform(asAnalyst(get("/api/review/cases?size=2&page=0")))
                .andExpect(jsonPath("$.content", hasSize(2)))
                .andExpect(jsonPath("$.content[0].id").value(newest.getId().toString()))
                .andExpect(jsonPath("$.totalElements").value(5))
                .andExpect(jsonPath("$.totalPages").value(3));
        mockMvc.perform(asAnalyst(get("/api/review/cases?size=2&page=2")))
                .andExpect(jsonPath("$.content", hasSize(1)));
        mockMvc.perform(asAnalyst(get("/api/review/cases?size=2&page=9")))
                .andExpect(jsonPath("$.content", hasSize(0)));
    }

    @Test
    void theOpenQueue_isOldestFirst_unlessAskedOtherwise() throws Exception {
        FraudCase older = modelCase("0.90", daysAgo(3));
        FraudCase newer = modelCase("0.90", daysAgo(1));

        mockMvc.perform(asAnalyst(get("/api/review/cases?status=OPEN")))
                .andExpect(jsonPath("$.content[0].id").value(older.getId().toString()));
        mockMvc.perform(asAnalyst(get("/api/review/cases?status=OPEN&sort=desc")))
                .andExpect(jsonPath("$.content[0].id").value(newer.getId().toString()));
    }

    @Test
    void theSizeIsCapped_andBadParametersAre400() throws Exception {
        mockMvc.perform(asAnalyst(get("/api/review/cases?size=1000")))
                .andExpect(jsonPath("$.size").value(100));
        mockMvc.perform(asAnalyst(get("/api/review/cases?page=-1"))).andExpect(status().isBadRequest());
        mockMvc.perform(asAnalyst(get("/api/review/cases?sort=sideways"))).andExpect(status().isBadRequest());
        mockMvc.perform(asAnalyst(get("/api/review/cases?from=" + day(0) + "&to=" + day(5))))
                .andExpect(status().isBadRequest());
        mockMvc.perform(asAnalyst(get("/api/review/cases?from=yesterday"))).andExpect(status().isBadRequest());
        mockMvc.perform(asAnalyst(get("/api/review/cases?status=NOPE"))).andExpect(status().isBadRequest());
        mockMvc.perform(asAnalyst(get("/api/review/cases?source=NOPE"))).andExpect(status().isBadRequest());
    }

    @Test
    void aDecidedCase_keepsItsDetectionData_andShowsWhoDecidedWhen() throws Exception {
        UUID transferId = UUID.randomUUID();
        history.save(new TransferHistory(transferId, UUID.randomUUID(), UUID.randomUUID(), new BigDecimal("450.00"), Instant.now()));
        scores.save(new TransferScore(transferId, new BigDecimal("0.9986"), "lr-test", "{}", "[]", Instant.now()));
        FraudCase c = cases.save(FraudCase.fromModel(transferId, new BigDecimal("0.9986"), "Model lr-test scored 0.9986", Instant.now()));
        decided(c, CaseStatus.CONFIRMED_FRAUD, otherAnalyst);

        mockMvc.perform(asAnalyst(get("/api/review/cases?status=CONFIRMED_FRAUD")))
                .andExpect(jsonPath("$.content[0].source").value("MODEL"))
                .andExpect(jsonPath("$.content[0].score").value(0.9986))
                .andExpect(jsonPath("$.content[0].summary").value("Model lr-test scored 0.9986"))
                .andExpect(jsonPath("$.content[0].modelVersion").value("lr-test"))
                .andExpect(jsonPath("$.content[0].decidedBy").value(otherAnalyst.toString()))
                .andExpect(jsonPath("$.content[0].decidedAt").isNotEmpty());
    }

    @Test
    void aRulesCase_hasNoScoreAndNoModelVersion() throws Exception {
        rulesCase(Instant.now());

        mockMvc.perform(asAnalyst(get("/api/review/cases")))
                .andExpect(jsonPath("$.content[0].score").value(nullValue()))
                .andExpect(jsonPath("$.content[0].modelVersion").value(nullValue()));
    }

    // ---- analytics --------------------------------------------------------------------------

    @Test
    void analytics_countsEachCaseOnce_andKeepsDetectionApartFromDecisions() throws Exception {
        rulesCase(daysAgo(0));                                                        // open, rules
        modelCase("0.90", daysAgo(0));                                                // open, model
        decided(modelCase("0.97", daysAgo(0)), CaseStatus.CONFIRMED_FRAUD, analyst);  // model, confirmed
        decided(modelCase("0.85", daysAgo(2)), CaseStatus.DISMISSED, otherAnalyst);   // model, dismissed
        modelCase("0.99", daysAgo(40));                                               // outside the 30 days

        mockMvc.perform(asAnalyst(get("/api/review/analytics")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.period.days").value(30))
                .andExpect(jsonPath("$.period.to").value(day(0)))
                .andExpect(jsonPath("$.cases.total").value(4))
                .andExpect(jsonPath("$.cases.open").value(2))
                .andExpect(jsonPath("$.cases.dismissed").value(1))
                .andExpect(jsonPath("$.cases.confirmedFraud").value(1))
                .andExpect(jsonPath("$.cases.rules").value(1))
                .andExpect(jsonPath("$.cases.model").value(3))
                .andExpect(jsonPath("$.model.scoredCases").value(3))
                .andExpect(jsonPath("$.model.averageScore").value(0.9067))
                .andExpect(jsonPath("$.model.highRiskCases").value(1))
                .andExpect(jsonPath("$.model.highRiskThreshold").value(0.95))
                .andExpect(jsonPath("$.decisions.decided").value(2))
                .andExpect(jsonPath("$.decisions.confirmedFraud").value(1))
                .andExpect(jsonPath("$.decisions.confirmedShare").value(0.5))
                .andExpect(jsonPath("$.decisions.averageMinutesToDecision").isNumber())
                .andExpect(jsonPath("$.decisions.byAnalyst", hasSize(2)))
                .andExpect(jsonPath("$.note").isNotEmpty());
    }

    @Test
    void analytics_rulesCasesAreLeftOutOfEveryScoreFigure() throws Exception {
        rulesCase(daysAgo(0));
        rulesCase(daysAgo(1));

        mockMvc.perform(asAnalyst(get("/api/review/analytics")))
                .andExpect(jsonPath("$.cases.total").value(2))
                .andExpect(jsonPath("$.model.scoredCases").value(0))
                .andExpect(jsonPath("$.model.averageScore").value(nullValue()))
                .andExpect(jsonPath("$.model.highRiskCases").value(0))
                .andExpect(jsonPath("$.decisions.confirmedShare").value(nullValue()))
                .andExpect(jsonPath("$.decisions.averageMinutesToDecision").value(nullValue()));
    }

    @Test
    void analytics_dailyHasOneEntryPerDay_withZeros_andSplitsBySource() throws Exception {
        rulesCase(daysAgo(0));
        modelCase("0.90", daysAgo(0));
        modelCase("0.90", daysAgo(0));
        modelCase("0.85", daysAgo(2));

        mockMvc.perform(asAnalyst(get("/api/review/analytics?days=7")))
                .andExpect(jsonPath("$.daily", hasSize(7)))
                .andExpect(jsonPath("$.daily[6].date").value(day(0)))
                .andExpect(jsonPath("$.daily[6].rules").value(1))
                .andExpect(jsonPath("$.daily[6].model").value(2))
                .andExpect(jsonPath("$.daily[4].date").value(day(2)))
                .andExpect(jsonPath("$.daily[4].model").value(1))
                .andExpect(jsonPath("$.daily[5].rules").value(0))
                .andExpect(jsonPath("$.daily[5].model").value(0));
    }

    @Test
    void analytics_scoreHistogram_usesAllScoredTransfers_inThePeriod() throws Exception {
        scored("0.0500", Instant.now(), "v1");
        scored("0.0500", Instant.now(), "v1");
        scored("0.9700", Instant.now(), "v1");
        scored("1.0000", Instant.now(), "v1");   // 1.0 goes in the last bar
        scored("0.5000", daysAgo(40), "v1");     // outside the period

        mockMvc.perform(asAnalyst(get("/api/review/analytics")))
                .andExpect(jsonPath("$.scoring.transfersScored").value(4))
                .andExpect(jsonPath("$.scoring.flaggedAtCaseThreshold").value(2))
                .andExpect(jsonPath("$.scoring.histogram", hasSize(10)))
                .andExpect(jsonPath("$.scoring.histogram[0].count").value(2))
                .andExpect(jsonPath("$.scoring.histogram[5].count").value(0))
                .andExpect(jsonPath("$.scoring.histogram[9].count").value(2))
                .andExpect(jsonPath("$.scoring.histogram[9].from").value(0.9));
    }

    @Test
    void analytics_aWiderWindowIncludesOlderCases() throws Exception {
        modelCase("0.90", daysAgo(40));

        mockMvc.perform(asAnalyst(get("/api/review/analytics?days=30")))
                .andExpect(jsonPath("$.cases.total").value(0));
        mockMvc.perform(asAnalyst(get("/api/review/analytics?days=60")))
                .andExpect(jsonPath("$.cases.total").value(1));
    }

    @Test
    void analytics_rejectsAnUnreasonablePeriod() throws Exception {
        mockMvc.perform(asAnalyst(get("/api/review/analytics?days=0"))).andExpect(status().isBadRequest());
        mockMvc.perform(asAnalyst(get("/api/review/analytics?days=366"))).andExpect(status().isBadRequest());
        mockMvc.perform(asAnalyst(get("/api/review/analytics?days=abc"))).andExpect(status().isBadRequest());
    }

    // ---- model metrics ----------------------------------------------------------------------

    @Test
    void theModelInfo_passesOnTheOfflineMetrics_andSaysTheyAreSynthetic() throws Exception {
        mockMvc.perform(asAnalyst(get("/api/review/model")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.modelVersion").value("fake-1"))
                .andExpect(jsonPath("$.metrics.roc_auc").value(0.9))
                .andExpect(jsonPath("$.metrics.at_threshold[0].threshold").value(0.8))
                .andExpect(jsonPath("$.trainedOn").value("synthetic data"))
                .andExpect(jsonPath("$.evaluation").value("offline"));
    }

    @Test
    void whenTheModelIsDown_theModelInfoIs503_andNothingElseBreaks() throws Exception {
        MODEL.goDown();

        mockMvc.perform(asAnalyst(get("/api/review/model"))).andExpect(status().isServiceUnavailable());
        mockMvc.perform(asAnalyst(get("/api/review/analytics"))).andExpect(status().isOk());
        mockMvc.perform(asAnalyst(get("/api/review/cases"))).andExpect(status().isOk());
    }

    // ---- who may look -----------------------------------------------------------------------

    @Test
    void customersAndCallersWithoutTheSecret_seeNothing() throws Exception {
        mockMvc.perform(asCustomer(get("/api/review/analytics"))).andExpect(status().isForbidden());
        mockMvc.perform(asCustomer(get("/api/review/model"))).andExpect(status().isForbidden());
        mockMvc.perform(asCustomer(get("/api/review/cases"))).andExpect(status().isForbidden());
        mockMvc.perform(get("/api/review/analytics")
                        .header("X-User-Id", analyst.toString()).header("X-User-Roles", "analyst"))
                .andExpect(status().isUnauthorized());
    }
}
