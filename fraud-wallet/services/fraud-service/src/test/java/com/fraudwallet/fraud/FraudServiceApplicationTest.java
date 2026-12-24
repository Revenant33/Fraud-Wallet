package com.fraudwallet.fraud;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.OffsetDateTime;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/**
 * The whole application starts against a real PostgreSQL: Flyway runs the migration, and we
 * check the table's guarantees and the security layer. Docker must be running.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class FraudServiceApplicationTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbc;

    private void insert(UUID transferId, UUID from, UUID to, double amount) {
        jdbc.update("INSERT INTO transfer_history (transfer_id, from_account_id, to_account_id, amount, occurred_at)"
                + " VALUES (?, ?, ?, ?, ?)", transferId, from, to, amount, OffsetDateTime.now());
    }

    @Test
    void healthIsOpen() throws Exception {
        mockMvc.perform(get("/actuator/health")).andExpect(status().isOk());
    }

    @Test
    void anApiOrInternalRequestWithoutTheSecret_is401() throws Exception {
        mockMvc.perform(get("/api/anything")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/internal/anything")).andExpect(status().isUnauthorized());
    }

    @Test
    void withTheSecret_aMissingRouteIs404_notBlockedByTheFilter() throws Exception {
        mockMvc.perform(get("/internal/anything").header("X-Internal-Auth", "test-secret"))
                .andExpect(status().isNotFound());
    }

    @Test
    void theSameTransferCannotBeStoredTwice() {
        UUID id = UUID.randomUUID();
        insert(id, UUID.randomUUID(), UUID.randomUUID(), 10);

        assertThatThrownBy(() -> insert(id, UUID.randomUUID(), UUID.randomUUID(), 10))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM transfer_history WHERE transfer_id = ?",
                Integer.class, id)).isEqualTo(1);
    }

    @Test
    void nonPositiveAmountsAndSelfTransfersAreRejectedByTheDatabase() {
        UUID account = UUID.randomUUID();
        assertThatThrownBy(() -> insert(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), 0))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> insert(UUID.randomUUID(), account, account, 5))
                .isInstanceOf(DataIntegrityViolationException.class);
    }
}
