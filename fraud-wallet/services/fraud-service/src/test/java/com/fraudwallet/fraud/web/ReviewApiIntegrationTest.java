package com.fraudwallet.fraud.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.time.Instant;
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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import com.fraudwallet.fraud.domain.FraudCase;
import com.fraudwallet.fraud.domain.FraudCaseRepository;
import com.fraudwallet.fraud.support.FakeTransactionService;

/**
 * The analyst's review queue end to end: the rules hold a transfer, a case appears, the analyst
 * approves or rejects it, and transaction-service (a fake here) is told. Real PostgreSQL; Docker must be running.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class ReviewApiIntegrationTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    private static final FakeTransactionService TRANSACTIONS = new FakeTransactionService();

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("transactions.base-url", TRANSACTIONS::baseUrl);
    }

    @AfterAll
    static void stop() {
        TRANSACTIONS.close();
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private FraudCaseRepository cases;

    private final UUID analyst = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        TRANSACTIONS.reset();
    }

    // ---- helpers ----------------------------------------------------------------------------

    private MockHttpServletRequestBuilder asAnalyst(MockHttpServletRequestBuilder request) {
        return request.header("X-Internal-Auth", "test-secret")
                .header("X-User-Id", analyst.toString())
                .header("X-User-Roles", "analyst");
    }

    private MockHttpServletRequestBuilder asCustomer(MockHttpServletRequestBuilder request) {
        return request.header("X-Internal-Auth", "test-secret")
                .header("X-User-Id", UUID.randomUUID().toString())
                .header("X-User-Roles", "customer");
    }

    /** The rules hold a transfer (3000 to a brand-new recipient); returns the id of the held transfer. */
    private UUID holdATransfer() throws Exception {
        UUID transferId = UUID.randomUUID();
        mockMvc.perform(post("/internal/check")
                        .header("X-Internal-Auth", "test-secret")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fromAccountId\":\"" + UUID.randomUUID() + "\",\"toAccountId\":\""
                                + UUID.randomUUID() + "\",\"amount\":3000.00,\"transferId\":\"" + transferId + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.decision").value("HOLD"));
        return transferId;
    }

    private UUID caseOf(UUID transferId) {
        return cases.findAll().stream().filter(c -> c.getTransferId().equals(transferId))
                .findFirst().orElseThrow().getId();
    }

    // ---- opening cases ----------------------------------------------------------------------

    @Test
    void aHeldTransfer_appearsInTheQueue_asARulesCase_once() throws Exception {
        UUID transferId = holdATransfer();

        mockMvc.perform(asAnalyst(get("/api/review/cases")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[?(@.transferId == '" + transferId + "')].source", hasItem("RULES")))
                .andExpect(jsonPath("$.content[?(@.transferId == '" + transferId + "')].status", hasItem("OPEN")));

        // The same transfer checked again must not create a second case.
        mockMvc.perform(post("/internal/check").header("X-Internal-Auth", "test-secret")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"fromAccountId\":\"" + UUID.randomUUID() + "\",\"toAccountId\":\"" + UUID.randomUUID()
                        + "\",\"amount\":3000.00,\"transferId\":\"" + transferId + "\"}")).andExpect(status().isOk());
        assertThat(cases.findAll().stream().filter(c -> c.getTransferId().equals(transferId))).hasSize(1);
    }

    @Test
    void anAllowedTransfer_opensNoCase() throws Exception {
        UUID transferId = UUID.randomUUID();

        mockMvc.perform(post("/internal/check").header("X-Internal-Auth", "test-secret")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fromAccountId\":\"" + UUID.randomUUID() + "\",\"toAccountId\":\""
                                + UUID.randomUUID() + "\",\"amount\":20.00,\"transferId\":\"" + transferId + "\"}"))
                .andExpect(jsonPath("$.decision").value("ALLOW"));

        assertThat(cases.existsByTransferId(transferId)).isFalse();
    }

    @Test
    void aHeldCheckWithoutTransferId_stillAnswers_butOpensNoCase() throws Exception {
        long before = cases.count();

        mockMvc.perform(post("/internal/check").header("X-Internal-Auth", "test-secret")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fromAccountId\":\"" + UUID.randomUUID() + "\",\"toAccountId\":\""
                                + UUID.randomUUID() + "\",\"amount\":3000.00}"))
                .andExpect(jsonPath("$.decision").value("HOLD"));

        assertThat(cases.count()).isEqualTo(before);
    }

    // ---- deciding ---------------------------------------------------------------------------

    @Test
    void approve_releasesTheTransfer_andClosesTheCaseAsDismissed() throws Exception {
        UUID transferId = holdATransfer();
        UUID caseId = caseOf(transferId);

        mockMvc.perform(asAnalyst(post("/api/review/cases/" + caseId + "/approve")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DISMISSED"))
                .andExpect(jsonPath("$.decidedBy").value(analyst.toString()));

        assertThat(TRANSACTIONS.calls()).hasSize(1);
        assertThat(TRANSACTIONS.calls().get(0).path()).isEqualTo("/internal/transfers/" + transferId + "/release");
        assertThat(TRANSACTIONS.calls().get(0).secretHeader()).isEqualTo("test-secret");
    }

    @Test
    void reject_stopsTheTransfer_andClosesTheCaseAsConfirmedFraud() throws Exception {
        UUID transferId = holdATransfer();
        UUID caseId = caseOf(transferId);

        mockMvc.perform(asAnalyst(post("/api/review/cases/" + caseId + "/reject")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CONFIRMED_FRAUD"));

        assertThat(TRANSACTIONS.calls().get(0).path()).isEqualTo("/internal/transfers/" + transferId + "/reject");
    }

    @Test
    void aDecidedCase_leavesTheQueue_andCannotBeDecidedAgain() throws Exception {
        UUID transferId = holdATransfer();
        UUID caseId = caseOf(transferId);
        mockMvc.perform(asAnalyst(post("/api/review/cases/" + caseId + "/approve"))).andExpect(status().isOk());

        mockMvc.perform(asAnalyst(post("/api/review/cases/" + caseId + "/reject")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CASE_ALREADY_DECIDED"));
        mockMvc.perform(asAnalyst(get("/api/review/cases?status=OPEN&size=100")))
                .andExpect(jsonPath("$.content[?(@.id == '" + caseId + "')]", hasSize(0)));
        mockMvc.perform(asAnalyst(get("/api/review/cases?status=DISMISSED")))
                .andExpect(jsonPath("$.content[?(@.id == '" + caseId + "')].transferId", hasItem(transferId.toString())));
        assertThat(TRANSACTIONS.calls()).hasSize(1); // the second decision never reached transaction-service
    }

    @Test
    void ifTransactionServiceIsDown_theCaseStaysOpen_andTheDecisionCanBeRepeated() throws Exception {
        UUID caseId = caseOf(holdATransfer());
        TRANSACTIONS.answerWith(503);

        mockMvc.perform(asAnalyst(post("/api/review/cases/" + caseId + "/approve")))
                .andExpect(status().isServiceUnavailable());
        assertThat(cases.findById(caseId).orElseThrow().getStatus().name()).isEqualTo("OPEN");

        TRANSACTIONS.answerWith(200);
        mockMvc.perform(asAnalyst(post("/api/review/cases/" + caseId + "/approve")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DISMISSED"));
    }

    @Test
    void ifTheTransferIsNoLongerHeld_theAnalystsDecisionIsStillRecorded() throws Exception {
        UUID caseId = caseOf(holdATransfer());
        TRANSACTIONS.answerWith(409);

        mockMvc.perform(asAnalyst(post("/api/review/cases/" + caseId + "/approve")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DISMISSED"));
    }

    @Test
    void aModelCase_isDecidedWithoutTouchingTransactionService() throws Exception {
        FraudCase modelCase = cases.save(FraudCase.fromModel(UUID.randomUUID(), new BigDecimal("0.9400"),
                "Model scored 0.94", Instant.now()));

        mockMvc.perform(asAnalyst(post("/api/review/cases/" + modelCase.getId() + "/reject")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CONFIRMED_FRAUD"));
        assertThat(TRANSACTIONS.calls()).isEmpty();
    }

    // ---- who may do what --------------------------------------------------------------------

    @Test
    void aCustomer_cannotSeeOrDecideCases() throws Exception {
        UUID caseId = caseOf(holdATransfer());

        mockMvc.perform(asCustomer(get("/api/review/cases"))).andExpect(status().isForbidden());
        mockMvc.perform(asCustomer(post("/api/review/cases/" + caseId + "/approve"))).andExpect(status().isForbidden());
        mockMvc.perform(asCustomer(post("/api/review/cases/" + caseId + "/reject"))).andExpect(status().isForbidden());
        assertThat(TRANSACTIONS.calls()).isEmpty();
        mockMvc.perform(asAnalyst(get("/api/review/cases")))
                .andExpect(jsonPath("$.content[?(@.id == '" + caseId + "')].status", hasItem("OPEN")));
    }

    @Test
    void withoutTheGatewaySecret_isRefused() throws Exception {
        mockMvc.perform(get("/api/review/cases")
                        .header("X-User-Id", analyst.toString()).header("X-User-Roles", "analyst"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void anUnknownCase_is404() throws Exception {
        mockMvc.perform(asAnalyst(post("/api/review/cases/" + UUID.randomUUID() + "/approve")))
                .andExpect(status().isNotFound());
        mockMvc.perform(asAnalyst(get("/api/review/cases?status=NOPE"))).andExpect(status().isBadRequest());
    }
}
