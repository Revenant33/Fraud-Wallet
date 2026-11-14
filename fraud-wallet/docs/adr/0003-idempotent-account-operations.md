# ADR 0003: Idempotent, locked debit and credit operations in account-service

- Status: accepted
- Date: 2026-11-14

## Context

Transfers are orchestrated by transaction-service, which will call account-service over the
network to debit one account and credit another. Two things go wrong on a network that never
happen inside one program:

1. **A call can time out even though the work was done.** The caller does not know if the money
   moved. If it retries a plain "debit 30" it may debit twice; if it does not retry, the transfer
   may be stuck half done.
2. **Several requests can hit the same account at the same moment** (two transfers from one
   account, a retry racing its original request).

Each service owns its own database, so we cannot wrap "debit here, credit there" in one
database transaction. The consistency has to come from the design of the calls.

## Decision

- Every debit and credit carries an **`operationId`** chosen by the caller. account-service
  records each successful operation in `account_operations` (primary key = the id). Sending the
  same request again returns the original result with `replayed: true` and moves no money.
  The same id with different parameters is refused (`409 OPERATION_ID_REUSED`).
  Only successful operations are remembered, so a rejected one (for example insufficient funds)
  can be retried later.
- The account row is **locked (`SELECT ... FOR UPDATE`) before anything else** in the
  transaction. Concurrent requests on one account therefore run one after another, and the
  replay check and the funds check always see the latest committed state.
- Rules in the domain, with matching constraints in the database: the balance is never negative;
  a debit needs an `ACTIVE` account; a credit is refused only on a `CLOSED` account, so **a
  refund always works, even if the account was frozen in between**.
- Business rule violations return `409` with a machine-readable `code` (`INSUFFICIENT_FUNDS`,
  `ACCOUNT_NOT_ACTIVE`, `OPERATION_ID_REUSED`), so other services decide what to do without
  parsing text.
- These endpoints live under **`/internal`**: they are for other services, not customers. The
  gateway will not route that prefix, and service-to-service authentication comes in phase 3.

## Consequences

- Positive: callers can retry safely, which is what makes timeouts, retries and a circuit
  breaker usable in phase 2b. Compensation (refund by crediting back) is a normal operation.
- Positive: correctness under concurrency is proven by an integration test that fires 20
  simultaneous debits at one account and 10 simultaneous retries of one operation.
- Negative: one extra table and one extra write per operation, and operations on one very busy
  account are serialised by the lock. Acceptable for this project; a real bank would shard or
  use an event-sourced ledger.
- Known gap, on purpose: the internal endpoints are unauthenticated and the service port is
  still published directly. Phase 2c (gateway) and phase 3 (service tokens) close this.
