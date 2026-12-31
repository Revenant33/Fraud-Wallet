# Fraud Wallet: project context for AI agents and new contributors

Give this file to your AI assistant at the start of a session. It explains the domain, the design, the conventions and exactly where the project stands. Last updated: 2026-12-31. If you change the project, update the "Current status" section.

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

- Team: one student (owner; Spring Boot level decent, new to Docker, banking and fraud). A colleague may help with the frontend only. The AI track (simulator, trainer, model-service) was done by the owner with the agent.
- **Deadline: about 2 January 2027** (shortened from the assumed 11 January). The project began on 21 October 2026. A separate individual DevOps project (CI/CD, IaC, cloud, monitoring) uses this app and is complete.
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
Client -> api-gateway (only public entry, 127.0.0.1:8080) -> services (private Docker network)
```

| Service | Role | Status |
|---|---|---|
| account-service | Customers, accounts, balances, idempotent debit/credit | Done |
| transaction-service | Transfers, idempotency, resumable saga, resilience, recovery job, history, outbox, fraud check, release/reject of held transfers | Done |
| api-gateway | Spring Cloud Gateway: single entry, JWT validation, trusted headers, rate limiting, routing (`/api/review/**` needs role `analyst`) | Done |
| fraud-service | Rules check (`/internal/check`), transfer history, outbox receiver, scoring poller, cases, analyst review queue | Done |
| model-service (Python, FastAPI) | `/score`: logistic-regression score and reasons, read from `app/model.json` | Done |
| Keycloak | Identity (OIDC, JWT, roles `analyst`), realm `fraud-wallet` | Done |
| React frontend | Customer app and, if time allows, analyst queue | In progress |

Cut from the original plan because of the deadline (list them as future work in the report): Kafka (replaced by an outbox and HTTP poller), a separate notification-service (folder holds only a contract), the model retraining loop, balance-based model features, multi-instance recovery, refund (reversal) of a confirmed fraud. Prometheus and Grafana were added later for the DevOps project.

Key decisions (details in `docs/adr/`):
- **Microservices, one PostgreSQL database and one DB role per service.** No service reads another's database; cross-service links are plain ids.
- **No Eureka, no Config Server** (ADR 0001): Docker Compose DNS gives service names (`http://account-service:8080`), and environment variables carry config.
- **Services are stateless**, so several copies could run behind a load balancer later.
- `/internal/**` endpoints are service-to-service only; the gateway does not route them.
- **Resilience4j, programmatic**: timeouts, retry, circuit breaker around `account-service` calls.
- **The transfer orchestrator is deliberately not `@Transactional`**: it must not hold a DB connection open during network calls. Each step saves its own state, so an interrupted transfer can be resumed.
- **Hybrid fraud detection** (ADR 0005): rules-only check before the transfer with a short timeout (on timeout the transfer is allowed and marked unchecked); the model scores after completion through an outbox and an HTTP poller. The model service is never on the transfer's critical path.
- **Model features v1 use history only** (current transfer plus the user's past transfers held by fraud-service; no balance). See `docs/ml/CONTRACT.md`.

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

## 6. Current status (2026-12-31)

| Phase | Content | State |
|---|---|---|
| 0 | Repo, compose with PostgreSQL, CI, conventions | Done |
| 1 | account-service | Done |
| 2 | Idempotent debit/credit, transaction-service, gateway, recovery job, history | Done |
| 3 | Keycloak, JWT at the gateway, ownership checks, protected `/internal/**`, rate limiting, self-attack | Done |
| 4 | fraud-service: rules check, outbox, scoring poller, cases, `UNDER_REVIEW`, analyst review queue | Done |
| 5 | AI: simulator, trainer, trained model, model-service, model card | Done |
| 6 | CI/CD (GitHub Actions, Sonar, Gitleaks, Trivy, GHCR), Terraform + Ansible + k3s on Azure, Kustomize, Prometheus/Grafana/Loki | Done (cluster is switched off between sessions: `bash infra/env.sh up`) |
| 7 | Account freeze (done), frontend, demo script, report | In progress |

Fraud thresholds: rules hold at amount 2000, block at 10000, velocity 5 transfers in 10 minutes holds, new recipient with amount above 500 holds. Model case at score 0.80 or more (`fraud.scoring.case-threshold`); sender account frozen at 0.95 or more (`fraud.scoring.freeze-threshold`), unfrozen when an analyst dismisses that case, sender and recipient frozen when an analyst confirms fraud.

The learning branch `lab/transaction-service` is paused and is not part of the deliverable.

### Implemented APIs

Everything is reached through the gateway at `http://localhost:8080` (bound to 127.0.0.1). The services' own ports are not published on the host.

account-service (routed as `/api/accounts/**`):
- `POST /api/accounts` (body `{ownerId, initialDeposit?}`), `GET /api/accounts/{id}`, `GET /api/accounts?ownerId=`
- Not routed by the gateway, reachable only inside the Docker network: `POST /internal/accounts/{accountId}/debit` and `/credit` with body `{operationId, amount}`. Idempotent: the same `operationId` returns the stored result with `replayed: true`; reusing it with different data is a 409. Refunds are allowed on FROZEN accounts; credit is refused only on CLOSED.

transaction-service (routed as `/api/transfers/**`):
- `POST /api/transfers` with header `Idempotency-Key` and body `{fromAccountId, toAccountId, amount}`. 201 new, 200 replay. Same key with a different body is 409.
- `GET /api/transfers/{id}`
- `GET /api/transfers?accountId=&page=0&size=20`: transfers where the account is sender or receiver, newest first. Response `{content, page, size, totalElements, totalPages}`. The size is capped at 100.

fraud-service (routed as `/api/review/**`, role `analyst` only):
- `GET /api/review/cases?status=OPEN&size=50`, `POST /api/review/cases/{id}/approve`, `POST /api/review/cases/{id}/reject`. Approve releases a held transfer and dismisses the case; reject fails the transfer (`REJECTED_BY_ANALYST`) and confirms the fraud. A case is decided once (409 `CASE_ALREADY_DECIDED`). Details: `docs/review-queue.md`.
- Internal only: `POST /internal/check` (rules check, 300 ms budget, fail-safe), outbox receiver.

account-service internal (new): `POST /internal/accounts/{id}/freeze` and `/unfreeze` (called by fraud-service with the shared secret).

transaction-service internal: `POST /internal/transfers/{id}/release` and `/reject` (called by fraud-service with the shared secret).

Gateway: adds `X-User-Id`, `X-User-Roles` and `X-Internal-Auth` after validating the JWT, and an `X-Request-Id` header (a fresh UUID) to every routed request and response. It is not applied to the gateway's own actuator endpoints.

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
- Fraud additions: `UNDER_REVIEW` (held for an analyst; released to `PENDING` on approval, or `FAILED` with `REJECTED_BY_ANALYST`), and the failure code `FRAUD_BLOCKED` (rules block).

### Resilience settings (transaction-service -> account-service)

Connect timeout 1 s, read timeout 2 s, 3 attempts with exponential backoff starting at 200 ms (only for unavailable/unknown outcomes), circuit breaker: sliding window 10 calls, minimum 5, opens at 50 percent failures, stays open 10 s, then half-open with 2 test calls. Rejections (4xx) are never retried and do not trip the breaker.

## 7. Known limitations (state them in the report)

- `initialDeposit` on account creation mints money (demo convenience).
- `/internal/**` is protected only by the shared secret (no TLS or network policy inside the cluster).
- JWT is validated at the gateway only; services trust the gateway's headers when the secret matches.
- A refund rejected on a closed account stays `REFUNDING` and needs a human; nothing alerts anyone.
- The recovery job and the scoring poller are designed for one instance each.
- The model is trained on synthetic data: 98% precision and 41% recall at threshold 0.80 on that data say nothing about real fraud.
- A confirmed fraud is not refunded (the accounts are frozen, the money is not reversed; future work). A freeze that failed because account-service was down is not retried.
- Rate limiting is in memory in the gateway (one instance).
- The `.trivyignore` accepts 4 Spring CVEs until 2027-07-15.
- Java caches DNS: the Dockerfile sets `-Dsun.net.inetaddr.ttl=5`.

## 8. Fraud and AI plan

1. **Before the transfer (fast, rules only)**: transaction-service calls fraud-service `POST /check` with a timeout of about 300 ms. Rules: amount limit, blocklist, velocity, large first transfer to a new recipient. Answer: allow, hold (`UNDER_REVIEW`) or block. On timeout the transfer is allowed and marked unchecked.
2. **After the transfer (model)**: a completed transfer writes an outbox row in the same DB transaction. A poller sends it to fraud-service (HTTP, at least once, idempotent on the transfer id). fraud-service stores it, computes features, calls model-service `/score`, and if the score is 0.80 or more opens a case; at 0.95 or more the sender's account is frozen (`AccountFreezer`, see `docs/account-freeze.md`). If model-service is down, the transfer is unaffected and the event is retried.
3. **Models (built)**: logistic regression (version `lr-v1-2026-12-30`), chosen for explainability and plain-Python serving; gradient boosting was a benchmark only (AUC 0.977 vs 0.949).
4. **Features (v1, history only)**: amount, amount versus the user's average, transfers in the last hour and 24 hours, amount sent in 24 hours, new recipient, first transfer, hour of day, distinct senders to the recipient in 24 hours. All computable by fraud-service from its own table, using only the past. Balance features may come in a later contract version.
5. **Data**: synthetic. A simulator generates users, normal behaviour and injected fraud scenarios (1 to 2 percent fraud). State clearly that results on synthetic data prove the pipeline, not real-world accuracy.
6. **Evaluation**: precision, recall, PR-AUC, confusion matrix, threshold choice, time-based split. Not accuracy.
7. **Explainability**: top contributing features returned with each score (SHAP if time allows).
8. **Serving (built)**: a separate FastAPI service reading `app/model.json` (mean, scale, coefficients), no sklearn and no pickle at serving, no published port. The `transform()` is shared with the trainer, so there is no train/serve skew.
9. **Retraining loop** (stretch): analyst decisions become labels; retrain; promote only if better on a fixed test set. Analysts only see flagged transfers, so labels are biased; mention it.
10. Hardware: tabular models train on a laptop in seconds or minutes.

The contract between fraud-service and model-service lives in `docs/ml/CONTRACT.md` (schemaVersion 1).

## 9. Security plan (summary)

Keycloak (OAuth2/OIDC, short-lived JWT, RBAC), ownership checks on every endpoint (derive the owner from the token), only the gateway public, rate limiting at the gateway, strict CORS, input validation and parameterized queries, secrets only in environment/Docker secrets with gitleaks in CI, non-root minimal containers plus image scans, label submission restricted to trusted roles. Every defence is verified by attacking it ourselves and documented as threat, attack tried, defence, result (manual IDOR, replay, brute-force and injection attempts). Priorities if time runs short: Keycloak (or the JWT fallback) and ownership checks, input validation, secrets out of code, CI scans.

## 10. Who does what

One student builds the platform, security, fraud-service, the AI track and the DevOps side with the agent writing and explaining the code. A colleague may build the React frontend from `FRONTEND_BRIEF.md` (API shapes and screens).

## 11. How to run it locally

Requirements: Docker Desktop (running), JDK 21+, Maven.

```bash
cp .env.example .env            # then set all passwords
docker compose up -d --build    # postgres, keycloak, account, transaction, fraud, model, gateway
docker compose ps               # wait for "healthy"
cd services/account-service && mvn verify
cd services/transaction-service && mvn verify   # needs Docker for Testcontainers
cd services/api-gateway && mvn verify
```

Quick check (Git Bash), through the gateway only:

```bash
curl -s -X POST http://localhost:8080/api/accounts -H "Content-Type: application/json" \
  -d '{"ownerId":"11111111-1111-1111-1111-111111111111","initialDeposit":100.00}'
```

Resilience exercise: make a transfer, `docker compose stop account-service`, send a transfer (it stays `PENDING`), `docker compose start account-service`, wait about a minute **without resending anything**, and the recovery job completes it. Balances change only once.

On Windows, use Git Bash for the `curl` examples, not PowerShell. If Testcontainers fails with an API-version error, the surefire `api.version=1.44` setting or a `.docker-java.properties` file fixes it.

## 12. Where to read more

- `README.md` (root) and each service's `README.md`
- `docs/adr/0001` to `0005` (decisions and reasons; 0005 is the hybrid fraud design)
- `docs/ml/CONTRACT.md` and `docs/ml/MODEL_CARD.md` (the model contract and the trained model's results and limits)
- `docs/review-queue.md` (analyst flow and try-it commands)
- `docs/bug-log.md` (problems met and how they were fixed)
- `CONTRIBUTING.md` (workflow and definition of done)
- The French school brief and report (chapters 1 and 2 drafted in LaTeX)

## 13. Instructions for the AI agent

- Read this file fully before answering, and treat section 6 as the source of truth for status. If the repository disagrees with this file, trust the repository and say so.
- Do not invent endpoints, tables or features that are not listed as done. Mark anything planned as planned.
- Never print or commit secrets. Never suggest committing `.env` or zip files.
- Keep changes small and on a branch; follow Conventional Commits. Run `mvn verify` before calling work done.
- Explain what each piece of code does and why, in simple words. The deadline means the agent writes the code, but the owner must be able to understand and defend it.
