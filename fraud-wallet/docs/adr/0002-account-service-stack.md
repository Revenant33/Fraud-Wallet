# ADR 0002: account-service stack and persistence choices

- Status: accepted
- Date: 2026-11-14

## Context

The first service sets the pattern the other four will copy. We need a stack that is
widely documented (solo project, learning while building) and choices that are safe by default
for a banking domain.

## Decision

- **Java 21, Spring Boot 3.5, Maven.** Long-term-support Java and the Boot line with the most
  documentation. A newer Boot major line exists; moving to it is a planned upgrade
  (Dependabot will propose it), not a Phase 1 concern.
- **Layered packages:** `web` (HTTP, DTOs), `service` (business logic), `domain`
  (entities, repositories). The service layer returns domain objects, never HTTP types.
- **Flyway owns the schema;** Hibernate runs with `ddl-auto: none`. The integration test runs
  the migrations and the mapping against a real PostgreSQL (Testcontainers), which catches
  mismatches between entity and table.
- **Money is `BigDecimal` / `NUMERIC(19,2)`,** never floating point, with a database
  `CHECK (balance >= 0)` as a second line of defence behind the code.
- **Identifiers can't be guessed:** UUID primary keys and 12-digit random account numbers
  from `SecureRandom`, not sequential numbers (prevents enumeration).
- **DTO records for the API** and `fail-on-unknown-properties: true`, so a client cannot set
  fields we never exposed (mass assignment).
- **Errors use RFC 9457 problem details** and never include stack traces or exception names.

## Consequences

- Positive: the same skeleton (package layout, error format, migration style, Dockerfile)
  is reused for transaction-service, fraud-service and notification-service.
- Positive: several OWASP risks are closed from the start (enumeration, mass assignment,
  information leakage).
- Negative: with `ddl-auto: none`, a forgotten migration shows up as a failing test or a runtime
  error instead of a startup failure. The integration test is what protects us.
- Known gap, on purpose: no authentication yet. See the service README, "Known limitations".
  Phase 3 fixes them and we attack them first to prove the fix.
