# Fraud Wallet: project context for AI agents and new contributors

Give this file to your AI assistant at the start of a session. It explains the domain, the design, the conventions and exactly where the project stands. Last updated: 2026-12-18. If you change the project, update the "Current status" section.

---

## 1. What the project is

A **mini online bank (digital wallet) whose core feature is fraud detection on transfers.**
It is an end-of-year school project (PFA) that must simulate a real enterprise project: brainstorm, design, code, test, secure, deploy.

- Users hold accounts and send money to other accounts.
- Every transfer gets a fast rules check before it executes, and a machine-learning score after it completes (hybrid design, ADR 0005).
- Suspicious transfers are held or flagged for a human **analyst**. The analyst's decision becomes a **label** that can be used to retrain the model.
- The system must stay correct when parts of it fail: no money lost, no money moved twice.

Out of scope (state this in the report): real KYC / identity verification, real card networks or bank integrations, multi-currency, graph-based mule detection (future work), a polished frontend.

## 2. Who and how

- Team: a student (owner, Spring Boot level decent, new to Docker, banking and fraud) and a colleague joining, who takes the AI track.
- **Deadline (assumed): about 11 January 2027.** The project began on 21 October 2026. On 14 December 2026 there were four weeks left; the plan in section 6 is built on that.
- The owner is learning, so explain concepts in simple language and explain every unfamiliar word. Because of the deadline, since 14 December the agent **writes the code and explains it** (what it does and why); the owner runs it, checks it and commits. Do not dump large amounts of unexplained code.
- Language: the school brief and the report are in French; code, commits and READMEs are in English.

## 3. Domain vocabulary (banking and fraud)

| Term | Meaning here |
|---|---|
| Account | Holds a balance; status ACTIVE, FROZEN or CLOSED |
| Debit / credit | Remove money from / add money to an account |
| Transfer | Move money from account A to account B: a debit then a credit |
| Refund (compensation) | If the credit fails for good after the debit, credit the source back |
| Idempotency | Doing the same request twice has the effect of once. Essential for money and retries |
| Idempotency key | Client-chosen unique label for one intended action (header `Idempotency-Key`) |
| Saga | A multi-step process across services with compensation, because no single database transaction spans services |
| Outbox | Pattern: write the event to a table in the same DB transaction as the state change, then deliver it separately (here by an HTTP poller, not Kafka) |
| Circuit breaker | Stops calling a failing service for a while so failures do not cascade |
| Velocity | How many transfers an account makes in a short window; a fraud signal |
| Feature | An input number for the ML model, e.g. amount versus the user's average |
| Label | The ground truth (fraud or legitimate) used to train the model |
| IDOR | Insecure direct object reference: reading another user's data by changing an id |

## 4. Architecture

```
Client -> Keycloak (login, gets a JWT)
Client -> api-gateway (only public entry, 127.0.0.1:8080; checks the JWT) -> services (private Docker network)
```

| Service | Role | Status |
|---|---|---|
| account-service | Customers, accounts, balances, idempotent debit/credit; owner-only access | Done |
| transaction-service | Transfers, idempotency, resumable saga, resilience, recovery job, history; owner checks | Done |
| api-gateway | Spring Cloud Gateway: single entry, JWT validation, identity headers, rate limiting, request id | Done |
| fraud-service | Fast rules check (`/check`), transfer history table, event receiver, model call, cases, review queue | Planned (phase 4) |
| model-service (Python, FastAPI + ONNX) | `/score`: model score and reasons | Planned (AI track) |
| Keycloak | Identity (OAuth2/OIDC, JWT, roles), realm imported from `infra/keycloak/realm-fraud-wallet.json` | Done (dev mode, port 8180 on 127.0.0.1) |
| React frontend | Minimal customer app and analyst queue | Planned (last week) |

Cut from the original plan because of the deadline (list them as future work in the report): Kafka (replaced by an outbox and HTTP poller), a separate notification-service (alerts become rows or log lines in fraud-service), Prometheus and Grafana (health endpoints and logs only), the model retraining loop (described, built only if there is slack), balance-based model features, multi-instance recovery.

Key decisions (details in `docs/adr/`):
- **Microservices, one PostgreSQL database and one DB role per service.** No service reads another's database; cross-service links are plain ids.
- **No Eureka, no Config Server** (ADR 0001): Docker Compose DNS gives service names (`http://account-service:8080`), and environment variables carry config.
- **Services are stateless**, so several copies could run behind a load balancer later.
- `/internal/**` endpoints are service-to-service only; the gateway does not route them.
- **Resilience4j, programmatic**: timeouts, retry, circuit breaker around `account-service` calls.
- **The transfer orchestrator is deliberately not `@Transactional`**: it must not hold a DB connection open during network calls. Each step saves its own state, so an interrupted transfer can be resumed.
- **Hybrid fraud detection** (ADR 0005): rules-only check before the transfer with a short timeout (on timeout the transfer is allowed and marked unchecked); the model scores after completion through an outbox and an HTTP poller. The model service is never on the transfer's critical path.
- **Authentication and identity propagation** (phase 3): Keycloak realm `fraud-wallet` with roles `customer`, `analyst`, `admin`. The gateway validates the JWT (signature, issuer, expiry), deletes any identity headers sent by the client, then adds `X-User-Id` (the token's `sub`), `X-User-Roles` and `X-Internal-Auth` (a shared secret from `INTERNAL_SHARED_SECRET` in `.env`). Services do not validate JWTs; they trust those headers only if `X-Internal-Auth` matches the secret (constant-time compare), otherwise 401. `/internal/**` also needs the secret, and transaction-service sends it on its calls to account-service. The owner of an account is always the caller, never a request field.
- **Ownership** (phase 3): another user's account or transfer answers 404, the same as "does not exist". transaction-service asks account-service (`GET /internal/accounts/{id}`) who owns the source account, and remembers owners in a small in-memory cache (owners never change), so known accounts still work, and transfers still resume, while account-service is down; an account never seen before gets a 503 during an outage. Idempotency keys are private per user (stored as SHA-256 of user id and key).
- **Rate limiting** (phase 3): in the gateway, in memory, per user: 120 requests per minute, and 10 transfer creations per minute; past that, 429 with `Retry-After`.
- **Model features v1 use history only** (current transfer plus the user's past transfers held by fraud-service; no balance). See `docs/ml/AI_GUIDE.md`.

## 5. Tech stack and conventions

- Java 21 target (a newer JDK works locally), Spring Boot 3.5.7, Spring Cloud 2025.0.0 (gateway), Maven, Spring Data JPA / Hibernate (`ddl-auto: none`, `open-in-view: false`), Flyway (schema owner; never edit an applied migration, add a new version), PostgreSQL 16.
- Money: `BigDecimal` / `NUMERIC(19,2)`, never floating point, with DB CHECK constraints.
- Layers: `web` (controllers, DTO records, exception handler) -> `service` (logic, no HTTP types) -> `domain` (entities, repositories, exceptions) -> `config`. Services return domain objects; controllers map them to DTOs.
- Errors: RFC 9457 problem details, no stack traces, machine-readable `code` on business conflicts (HTTP 409).
- Security defaults already in place: `fail-on-unknown-properties: true` (mass-assignment defence), UUID ids, secure random account numbers, no secrets in git, actuator limited to `health`, only the gateway publishes a port.
- Tests: JUnit 5, Mockito, AssertJ, MockMvc, Testcontainers (real PostgreSQL). Surefire sets `api.version=1.44` to work with Docker Engine 29. Test files go in `src/test/java`, never in `src/main/java`.
- Git: branch `type/short-description`, Conventional Commits (`feat(transaction): ...`), pull request, squash merge. Never commit directly to `main`. Never commit `.env`, secrets or zip files. See `CONTRIBUTING.md`.
- CI (GitHub Actions): gitleaks secret scan, compose validation, build and test matrix over the services. Verify that `api-gateway` is in the matrix of `.github/workflows/ci.yml` and in `.github/dependabot.yml`. Dependabot is enabled.
- Project method: Scrum allégé (weekly sprints, GitHub Project board, short written retrospective) with XP practices (tests, CI, small increments, code review once two people work).

## 6. Current status (2026-12-18)

| Phase | Content | State |
|---|---|---|
| 0 | Repo, compose with PostgreSQL, CI, conventions | Done |
| 1 | account-service | Done |
| 2a | Idempotent, row-locked debit/credit | Done |
| 2b | transaction-service: timeouts, retry, circuit breaker, resumable transfers | Done |
| 2c | api-gateway as the only public entry, side ports closed | Done |
| Cleanups | Actuator limited to `health`; gateway context test; request id filter; automatic recovery of stuck transfers; paginated transfer history | Done, merged |
| 3 | Keycloak, JWT at the gateway, ownership checks, protect `/internal/**`, rate limiting, self-attack log | Done (`docs/security/self-attack-log.md`) |
| 4 | fraud-service (rules, `/check`, history table, outbox poller, cases, review queue), `UNDER_REVIEW` state | **Next (week 2)** |
| 5 | AI track: simulator, features, model, ONNX, FastAPI | Planned, runs in parallel with 3 and 4 |
| 6 | Integration, fail-safe tests, CI image scan, full compose, deployment | Planned (week 3) |
| 7 | Minimal frontend, demo script, report | Planned (week 4) |

The learning branch `lab/transaction-service` is paused and is not part of the deliverable.

### Four-week plan (14 December 2026 to about 10 January 2027)

| Week | Owner (Java and platform) | Colleague (AI) |
|---|---|---|
| 1 (14 to 20 Dec) | Keycloak with an imported realm (time-box 3 days; fallback: self-issued JWT login), JWT check at the gateway, ownership checks, protect `/internal/**` | Python setup, `CONTRACT.md`, simulator, features |
| 2 (21 to 27 Dec) | fraud-service, outbox and poller, event receiver, review queue | Training, ONNX export, FastAPI model-service |
| 3 (28 Dec to 3 Jan) | Integrate model-service, fail-safe tests, self-attack tests, image scan, full stack | Metrics table, tests, integration help |
| 4 (4 to 10 Jan) | Minimal frontend, deployment, demo script, report, buffer | Report section on the model, demo data |

### Implemented APIs

Everything is reached through the gateway at `http://localhost:8080` (bound to 127.0.0.1) and needs a valid `Authorization: Bearer <token>`, otherwise 401. The services' own ports are not published on the host.

Get a token (Git Bash). Test users: alice (`alice123`, id `11111111-...`), bob (`bob12345`, id `22222222-...`), analyst1 (`analyst123`). Tokens last about 5 minutes.

```bash
gettoken() { curl -s -X POST http://localhost:8180/realms/fraud-wallet/protocol/openid-connect/token \
  -d grant_type=password -d client_id=fraud-wallet-web -d username=$1 -d password=$2 \
  | sed 's/.*"access_token":"\([^"]*\)".*/\1/'; }
TA=$(gettoken alice alice123)
```

account-service (routed as `/api/accounts/**`):
- `POST /api/accounts` (body `{initialDeposit?}`; the owner is the caller, and an `ownerId` in the body is a 400), `GET /api/accounts/{id}` (404 if it is not yours), `GET /api/accounts` (the caller's accounts).
- Not routed by the gateway, reachable only inside the Docker network and only with the shared secret: `GET /internal/accounts/{id}` (id, ownerId, status), and `POST /internal/accounts/{accountId}/debit` and `/credit` with body `{operationId, amount}`. Idempotent: the same `operationId` returns the stored result with `replayed: true`; reusing it with different data is a 409. Refunds are allowed on FROZEN accounts; credit is refused only on CLOSED.

transaction-service (routed as `/api/transfers/**`):
- `POST /api/transfers` with header `Idempotency-Key` and body `{fromAccountId, toAccountId, amount}`. The caller must own the source account (otherwise 404). 201 new, 200 replay. Same key with a different body is 409. An overdraft is stored as a transfer with status `FAILED` and `failureCode` `INSUFFICIENT_FUNDS` (HTTP 201). 503 if ownership cannot be checked.
- `GET /api/transfers/{id}`: visible to the owner of the sending or the receiving account.
- `GET /api/transfers?accountId=&page=0&size=20`: the caller must own the account. Transfers where it is sender or receiver, newest first. Response `{content, page, size, totalElements, totalPages}`. The size is capped at 100.

Gateway: adds an `X-Request-Id` header (a fresh UUID) to every routed request and response. It is not applied to the gateway's own actuator endpoints. Returns 429 when a rate limit is exceeded.

### Transfer state machine

```
PENDING --debit ok--> DEBITED --credit ok--> COMPLETED
   |                     |
   | debit rejected      | credit rejected
   v                     v
 FAILED              REFUNDING --refund ok--> FAILED
```

- A **definitive rejection** (insufficient funds, account not found/closed) ends or reverses the transfer.
- An **unknown outcome** (timeout, service down) keeps the state, records the error and stops. Resending the same request with the same `Idempotency-Key` resumes it. Debit, credit and refund use operation ids derived deterministically from the transfer id, so account-service applies each at most once.
- **Automatic recovery**: `StuckTransferRecovery` (a scheduled job) finds transfers in `PENDING`, `DEBITED` or `REFUNDING` that have not changed for a while and resumes them. Settings: `transfer.recovery.min-age-seconds` (default 30) and `transfer.recovery.interval-ms` (default 15000). Optimistic locking (`@Version`) makes a clash with a live request safe: one save fails and the job skips that transfer. Designed for a single instance.
- Planned addition: `UNDER_REVIEW` (held for an analyst) and the failure code `FRAUD_BLOCKED`.

### Resilience settings (transaction-service -> account-service)

Connect timeout 1 s, read timeout 2 s, 3 attempts with exponential backoff starting at 200 ms (only for unavailable/unknown outcomes), circuit breaker: sliding window 10 calls, minimum 5, opens at 50 percent failures, stays open 10 s, then half-open with 2 test calls. Rejections (4xx) are never retried and do not trip the breaker.

## 7. Known limitations (state them in the report)

- **Shared secret**: services trust the identity headers because they carry `X-Internal-Auth`. If the secret leaks, identities can be forged by anyone who can reach a service inside the network. The stronger design is for every service to validate the JWT itself (future work).
- Rate limits are in memory and per gateway instance; several gateways would need a shared store such as Redis.
- Keycloak runs in `start-dev` mode (no HTTPS, embedded database): fine for the demo, not for production. Tokens cannot be revoked before they expire (about 5 minutes).
- `initialDeposit` on account creation mints money (demo convenience).
- The owner cache in transaction-service is per instance and in memory. After a restart, a transfer from an account not yet seen during an outage is refused with 503.
- No fraud check yet.
- A refund rejected on a closed account stays `REFUNDING` and needs a human; nothing alerts anyone.
- The recovery job is designed for one instance of transaction-service.
- Services receive `X-Request-Id` but do not log it yet.
- Java caches DNS: the Dockerfile sets `-Dsun.net.inetaddr.ttl=5`.

## 8. Fraud and AI plan

1. **Before the transfer (fast, rules only)**: transaction-service calls fraud-service `POST /check` with a timeout of about 300 ms. Rules: amount limit, blocklist, velocity, large first transfer to a new recipient. Answer: allow, hold (`UNDER_REVIEW`) or block. On timeout the transfer is allowed and marked unchecked.
2. **After the transfer (model)**: a completed transfer writes an outbox row in the same DB transaction. A poller sends it to fraud-service (HTTP, at least once, idempotent on the transfer id). fraud-service stores it, computes features, calls model-service `/score`, and if the score is high opens a case and may freeze the account. If model-service is down, the transfer is unaffected and the event is retried.
3. **Models**: logistic regression baseline, then gradient boosting (XGBoost or LightGBM). Class imbalance handled with weights. Optional anomaly detector.
4. **Features (v1, history only)**: amount, amount versus the user's average, transfers in the last hour and 24 hours, amount sent in 24 hours, new recipient, first transfer, hour of day, distinct senders to the recipient in 24 hours. All computable by fraud-service from its own table, using only the past. Balance features may come in a later contract version.
5. **Data**: synthetic. A simulator generates users, normal behaviour and injected fraud scenarios (1 to 2 percent fraud). State clearly that results on synthetic data prove the pipeline, not real-world accuracy.
6. **Evaluation**: precision, recall, PR-AUC, confusion matrix, threshold choice, time-based split. Not accuracy.
7. **Explainability**: top contributing features returned with each score (SHAP if time allows).
8. **Serving**: a separate FastAPI service over an ONNX model, with no published port. Never load untrusted pickle files.
9. **Retraining loop** (stretch): analyst decisions become labels; retrain; promote only if better on a fixed test set. Analysts only see flagged transfers, so labels are biased; mention it.
10. Hardware: tabular models train on a laptop in seconds or minutes.

Full step-by-step guide for the AI track: `docs/ml/AI_GUIDE.md`. The contract between fraud-service and model-service lives in `docs/ml/CONTRACT.md` (to be written first).

## 9. Security plan (summary)

Implemented in phase 3: Keycloak (OAuth2/OIDC, short-lived JWT, roles), ownership checks (the owner comes from the token), only the gateway public, locked `/internal/**`, rate limiting at the gateway. Still to do: strict CORS, input validation and parameterized queries, secrets only in environment/Docker secrets with gitleaks in CI, non-root minimal containers plus image scans, label submission restricted to trusted roles. Every defence is verified by attacking it ourselves and documented as threat, attack tried, defence, result (manual IDOR, replay, brute-force and injection attempts). Priorities if time runs short: input validation, secrets out of code, CI image scans.

## 10. Suggested split between two people

| Area | Phases | Notes |
|---|---|---|
| Platform, security, core banking, fraud-service | 3, 4, 6 | Keycloak, ownership checks, outbox, rules, review queue, deployment |
| AI | 5 | Python: simulator, features, model, FastAPI model-service |
| Frontend | 7 | Minimal React: customer app, analyst queue |

Agree API contracts (endpoints and JSON shapes) in `docs/` before two people build things that talk to each other. Both people must understand the whole system.

## 11. How to run it locally

Requirements: Docker Desktop (running), JDK 21+, Maven.

```bash
cp .env.example .env            # then set all passwords, and INTERNAL_SHARED_SECRET (openssl rand -hex 32)
docker compose up -d --build    # postgres, keycloak, account-service, transaction-service, api-gateway
docker compose ps               # wait for "healthy"
cd services/account-service && mvn verify
cd services/transaction-service && mvn verify   # needs Docker for Testcontainers
cd services/api-gateway && mvn verify
```

Quick check (Git Bash), through the gateway only (see section 6 for `gettoken`):

```bash
TA=$(gettoken alice alice123)
curl -s -X POST http://localhost:8080/api/accounts -H "Authorization: Bearer $TA" \
  -H "Content-Type: application/json" -d '{"initialDeposit":100.00}'
```

Resilience exercise: make one transfer between the two accounts first (this lets transaction-service remember who owns them), then `docker compose stop account-service`, send another transfer (it stays `PENDING`), `docker compose start account-service`, wait about a minute **without resending anything**, and the recovery job completes it. Balances change only once.

On Windows, use Git Bash for the `curl` examples, not PowerShell. If Testcontainers fails with an API-version error, the surefire `api.version=1.44` setting or a `.docker-java.properties` file fixes it.

## 12. Where to read more

- `README.md` (root) and each service's `README.md`
- `docs/adr/0001` to `0005` (decisions and reasons; 0005 is the hybrid fraud design)
- `docs/security/self-attack-log.md` (what we tried against our own system, and what stopped it)
- `docs/ml/AI_GUIDE.md` (the AI track, step by step)
- `docs/bug-log.md` (problems met and how they were fixed)
- `CONTRIBUTING.md` (workflow and definition of done)
- The French school brief and report (chapters 1 and 2 drafted in LaTeX)

## 13. Instructions for the AI agent

- Read this file fully before answering, and treat section 6 as the source of truth for status. If the repository disagrees with this file, trust the repository and say so.
- Do not invent endpoints, tables or features that are not listed as done. Mark anything planned as planned.
- Never print or commit secrets. Never suggest committing `.env` or zip files.
- Keep changes small and on a branch; follow Conventional Commits. Run `mvn verify` before calling work done.
- Explain what each piece of code does and why, in simple words. The deadline means the agent writes the code, but the owner must be able to understand and defend it.
