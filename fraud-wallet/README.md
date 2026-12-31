# Fraud Wallet

A mini online-banking platform whose core is **fraud detection on transfers**.
Spring Boot microservices, Keycloak security, a trained fraud model, Docker, Kubernetes, CI/CD, monitoring.
End-of-year school project (PFA), built by one student.

> Status: **backend complete** (accounts, transfers, security, rules, trained model, analyst review queue, CI/CD,
> cloud deployment, monitoring). Frontend in progress. See [docs/PROJECT_CONTEXT.md](docs/PROJECT_CONTEXT.md)
> for the full picture and `docs/adr/` for the decisions.

## How it works

```
Client -> api-gateway (only published port, validates the JWT from Keycloak)
              |-> account-service      customers, accounts, balances
              |-> transaction-service  transfers (saga), idempotency, history
              |-> fraud-service        rules check, scoring, cases, analyst review queue
                                          |-> model-service (Python, trained model, /score)
        PostgreSQL (one database + one role per service)
```

- **Transfers are a resumable saga**: a debit then a credit. If a service is down the transfer stays in progress
  and a background job finishes it later. Money is never moved twice.
- **Fraud detection is hybrid** ([ADR 0005](docs/adr/0005-hybrid-fraud-detection.md)):
  1. *Before* the transfer, a fast rules check (amount limits, velocity, new recipient). It answers allow, hold
     (`UNDER_REVIEW`) or block. If fraud-service does not answer in 300 ms the transfer goes through, marked unchecked (fail-safe).
  2. *After* the transfer, an outbox event reaches fraud-service, which computes 9 features and asks the
     model-service for a score. A score of 0.80 or more opens a case for an analyst.
- **Analyst review queue**: a user with the `analyst` role lists open cases and approves (releases the held transfer)
  or rejects it. The decision is recorded once, as a label. See [docs/review-queue.md](docs/review-queue.md).
- **Account freeze**: a model score of 0.95 or more freezes the sender's account at once; an analyst can unfreeze it
  (false alarm) or, on confirmed fraud, freeze the recipient too. See [docs/account-freeze.md](docs/account-freeze.md).
- **Security**: Keycloak login, JWT checked at the gateway, the gateway adds trusted headers and a shared secret,
  services refuse calls without it, `/internal/**` is never routed, rate limiting at the gateway.

## Repository layout

```
fraud-wallet/
├── services/
│   ├── api-gateway/            Spring Cloud Gateway: JWT, routing, rate limiting
│   ├── account-service/        customers, accounts, balances
│   ├── transaction-service/    transfers, idempotency, saga, recovery job, outbox
│   ├── fraud-service/          rules, scoring, cases, review queue
│   └── notification-service/   not built (contract only, listed as future work)
├── ml/
│   ├── model-service/          FastAPI service, serves app/model.json (no sklearn at serving)
│   ├── trainer/                synthetic data simulator + training script
│   └── reference_features.py   executable definition of the 9 features
├── infra/
│   ├── terraform/ ansible/     Azure VM + k3s, provisioned as code
│   ├── keycloak/               imported realm
│   ├── postgres/init/          one database + one role per service
│   └── env.sh                  up | destroy | recreate the cloud environment
├── k8s/                        Kustomize base + dev/staging/prod overlays, monitoring stack
├── docs/                       PROJECT_CONTEXT, ADRs, ML contract + model card, security, review queue
├── frontend/                   React app (in progress)
├── docker-compose.yml          local platform
└── .env.example                template for local secrets (copy to .env)
```

CI/CD lives in `.github/` at the root of the git repository (one level above this folder).

## Run it locally

Requirements: Docker Desktop (running). JDK 21+ and Maven only to run the tests.

```bash
cp .env.example .env            # then edit the passwords (never commit .env)
docker compose up -d --build
docker compose ps               # wait until everything is "healthy"
```

Only the gateway (`127.0.0.1:8080`) and Keycloak (`127.0.0.1:8180`) are reachable from your machine.

Demo users (local realm only): `alice / alice123` and `bob / bob12345` (customers),
`analyst1 / analyst123` (role `analyst`). Get a token (Git Bash):

```bash
curl -s -X POST http://127.0.0.1:8180/realms/fraud-wallet/protocol/openid-connect/token \
  -d grant_type=password -d client_id=fraud-wallet-web -d username=alice -d password=alice123
```

Main endpoints, all through the gateway with `Authorization: Bearer <token>`:

| Endpoint | Purpose |
| --- | --- |
| `POST /api/accounts`, `GET /api/accounts/{id}`, `GET /api/accounts` | accounts |
| `POST /api/transfers` (header `Idempotency-Key`) | create a transfer |
| `GET /api/transfers/{id}`, `GET /api/transfers?accountId=&page=&size=` | one transfer, history |
| `GET /api/review/cases?status=OPEN` (analyst) | the review queue |
| `POST /api/review/cases/{id}/approve` or `/reject` (analyst) | decide a case |

Service READMEs: [account-service](services/account-service/README.md),
[transaction-service](services/transaction-service/README.md), [model-service](ml/model-service/README.md),
[trainer](ml/trainer/README.md).

Run the tests of a service (Docker needed for Testcontainers):

```bash
cd services/transaction-service && mvn verify
cd ml/model-service && python -m pytest tests ../tests
```

Stop everything: `docker compose down` (add `-v` to wipe the data).

## The model

Logistic regression on 9 history-only features, trained on synthetic data (400 users, 30 days, injected takeover
bursts, drains and mule collections). Test set: ROC AUC 0.95; at the 0.80 threshold, 98% precision and 41% recall.
Synthetic results prove the pipeline, not real-world accuracy. Details and limits: [docs/ml/MODEL_CARD.md](docs/ml/MODEL_CARD.md).

## DevOps

GitHub Actions: build and tests with JaCoCo, SonarQube Cloud, Gitleaks, Trivy (CRITICAL fails the build), 5 images
pushed to GHCR. CD: staging automatically, production after a manual approval, plus a rollback workflow.
Terraform + Ansible build an Azure VM running k3s; Kustomize overlays per environment; Prometheus, Alertmanager,
Grafana, Loki and Alloy for monitoring with 5 alert rules. `bash infra/env.sh up|destroy|recreate`.

## Working rules

See [CONTRIBUTING.md](CONTRIBUTING.md): branching, commit messages, definition of done.

## Roadmap

| Phase | Content | State |
| --- | --- | --- |
| 0 | Repo, Compose + PostgreSQL, CI | Done |
| 1 | account-service | Done |
| 2 | Idempotent debit/credit, transaction-service, gateway, recovery job | Done |
| 3 | Keycloak, JWT, ownership checks, rate limiting, self-attack | Done |
| 4 | fraud-service: rules, outbox, scoring, cases, review queue | Done |
| 5 | AI: simulator, trained model, model-service | Done |
| 6 | CI/CD, Terraform + Ansible, Kubernetes, monitoring | Done |
| 7 | Frontend, demo, report | In progress |

Left out on purpose because of the deadline, and listed as future work: Kafka, a separate notification service,
automatic model retraining from analyst labels, balance-based model features, refund (reversal) of a confirmed
fraud (the accounts are frozen, the money is not given back), Redis-based rate limiting, JWT validation inside every service, TLS inside the cluster, network policies.
