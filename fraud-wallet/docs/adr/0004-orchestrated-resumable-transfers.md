# ADR 0004: Orchestrated, resumable transfers and the resilience policy

- Status: accepted
- Date: 2026-11-15

## Context

A transfer changes two accounts, and both live in account-service's database. transaction-service
cannot wrap "debit A, credit B" in one database transaction (ADR 0003). It has to make two
network calls, and between them anything can happen: a timeout, a crash, the other service
restarting, a refusal on the second call after the first already succeeded.

We need to answer three questions:

1. Who coordinates the steps, and where is the progress remembered?
2. What do we do when a call fails, according to *how* it failed?
3. How do we stop a failing service from dragging us down with it?

## Decision

**One coordinator, with its progress stored.** transaction-service runs the steps itself
(orchestration, not events yet) and stores a `Transfer` with a status:
`PENDING -> DEBITED -> COMPLETED`, or `PENDING -> FAILED`, or `DEBITED -> REFUNDING -> FAILED`.
Each change is saved on its own, before moving on. The code is not `@Transactional`: holding a
database transaction open while waiting for another service would tie up connections exactly when
that service is slow.

**Two kinds of failure, treated differently.**

| What happened | Meaning | What we do |
| --- | --- | --- |
| account-service answered "no" (409, 404, other 4xx) | Definitive. Nothing moved. | Never retry. Debit refused: `FAILED`. Credit refused: refund the debit. |
| Timeout, connection error, 5xx, 408/429, breaker open | We do not know what happened. | Retry briefly; if still failing, leave the transfer in flight and stop. |

An unknown outcome is never turned into a failure or a refund: the debit might have succeeded,
so refunding could create money. The transfer simply waits.

**Resume instead of recover.** Sending the same `POST /api/transfers` with the same
`Idempotency-Key` continues the existing transfer from its stored status. The operation ids sent
to account-service are derived from the transfer id (`debit`, `credit`, `refund`), so repeating a
step is recognised by account-service and moves nothing. Same key with a different body is
refused (`409 IDEMPOTENCY_KEY_REUSED`). The key is also protected by a UNIQUE constraint, so two
simultaneous requests cannot create two transfers.

**Resilience policy (Resilience4j, used in code, not through annotations).**

- Connect timeout 1 s, read timeout 2 s: no call waits forever.
- Retry: 3 attempts, exponential backoff starting at 200 ms, only for unknown-outcome failures.
- Circuit breaker around the calls: opens when half of the last 10 calls failed (after at least
  5), stays open 10 s, then lets 2 trial calls through. Only unknown-outcome failures count:
  refusals prove the service is alive. While open, calls fail immediately.
- The retry wraps the breaker, so every attempt is counted and an open breaker stops retrying.
- All values live in `application.yml` under `accounts.*`.

## Consequences

- Positive: a crash or outage at any point leaves a transfer that can be finished by repeating the
  request, and the stored status says exactly where it stands. Money is never moved twice.
- Positive: while account-service is down, transaction-service answers quickly instead of piling
  up blocked threads, and it recovers by itself once the service is back.
- Negative: the caller sees `201`/`200` with a `status` that may still be `PENDING` or `DEBITED`
  and has to repeat the request to finish it. Phase 4 adds a background job (and Kafka) that
  resumes stuck transfers automatically.
- Negative: if a refund is refused (for example the source account was closed meanwhile) the
  transfer stays `REFUNDING` and needs a human. Rare by design (credits work on frozen accounts),
  and visible because the state never becomes final.
- Known gap, on purpose: no authentication, and no fraud check yet. Phase 3 and phase 4/5.
