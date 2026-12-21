# Fraud Wallet

A mini online-banking platform whose core is **fraud detection on transfers**.
Spring Boot microservices, Keycloak security, a trained fraud model, Docker, CI/CD.
End-of-year project, built by a two-person team.

> Status: **Phase 4 next (fraud-service).** Accounts, the transfer saga, the gateway and the security layer (Keycloak, JWT, ownership checks, rate limiting) are done.
> See [docs/PROJECT_CONTEXT.md](docs/PROJECT_CONTEXT.md) for the full picture and `docs/adr/` for the decisions.

## How it works

```
Client -> Keycloak (login) / api-gateway (the only service port, checks the token) -> account-service, transaction-service
                                                        |
                                              PostgreSQL (one database per service)
```

- A transfer is a debit then a credit, run as a resumable saga: if a service is down, the transfer stays in progress and a background job finishes it later. Money is never moved twice.
- Fraud detection is hybrid: a fast rules check before a transfer, a machine-learning score after it (ADR 0005). Planned.

## Repository layout

```
fraud-wallet/
├── services/
│   ├── api-gateway/            Spring Cloud Gateway, the only public entry
│   ├── account-service/        customers, accounts, balances
│   ├── transaction-service/    transfers, idempotency, saga, recovery job, history
│   └── fraud-service/          planned: rules, outbox receiver, cases, review queue
├── ml/                         planned: Python simulator, features, training, model-service
├── frontend/                   planned: minimal React app
├── infra/
│   └── postgres/init/          creates one database + one role per service
├── docs/
│   ├── PROJECT_CONTEXT.md      status, design, conventions (start here)
│   ├── adr/                    Architecture Decision Records
│   ├── ml/                     AI track guide and contract
│   └── security/               threat model, scan reports, self-attack log
├── .github/workflows/          CI pipeline
├── docker-compose.yml          local platform
└── .env.example                template for local secrets (copy to .env)
```

## Run it

Requirements: Docker Desktop (running). JDK 21+ and Maven only to run the tests.

```bash
cp .env.example .env            # then edit the passwords; set INTERNAL_SHARED_SECRET with: openssl rand -hex 32
docker compose up -d --build    # postgres, keycloak, account-service, transaction-service, api-gateway
docker compose ps               # wait until everything shows "healthy"
```

Only the gateway (`http://localhost:8080`) and Keycloak (`http://localhost:8180`) are reachable from your
machine. Every API call needs a login token. Get one and create an account (Git Bash on Windows, not PowerShell;
test users: alice / alice123, bob / bob12345):

```bash
TA=$(curl -s -X POST http://localhost:8180/realms/fraud-wallet/protocol/openid-connect/token \
  -d grant_type=password -d client_id=fraud-wallet-web -d username=alice -d password=alice123 \
  | sed 's/.*"access_token":"\([^"]*\)".*/\1/')
curl -s -X POST http://localhost:8080/api/accounts -H "Authorization: Bearer $TA" \
  -H "Content-Type: application/json" -d '{"initialDeposit":100.00}'
```

Tokens last about 5 minutes; fetch a new one when you get a 401.

Main endpoints (all through the gateway):

| Endpoint | Purpose |
| --- | --- |
| `POST /api/accounts`, `GET /api/accounts/{id}`, `GET /api/accounts` | your accounts (the owner is the logged-in user) |
| `POST /api/transfers` (header `Idempotency-Key`) | create a transfer |
| `GET /api/transfers/{id}` | one transfer |
| `GET /api/transfers?accountId=&page=&size=` | transfer history, newest first, paginated |

See the service READMEs ([account-service](services/account-service/README.md),
[transaction-service](services/transaction-service/README.md)) for details, tests and troubleshooting.

Run the tests of a service:

```bash
cd services/transaction-service && mvn verify    # needs Docker for Testcontainers
```

Stop everything (data is kept in a Docker volume), or wipe the data too:

```bash
docker compose down
docker compose down -v
```

## Working rules

See [CONTRIBUTING.md](CONTRIBUTING.md): branching, commit messages, and the
definition of done for each change.

## Roadmap

| Phase | Content | State |
| --- | --- | --- |
| 0 | Repo, Compose + PostgreSQL, CI | Done |
| 1 | account-service | Done |
| 2 | Idempotent debit/credit, transaction-service, gateway, recovery job | Done |
| 3 | Keycloak, JWT, ownership checks, rate limiting, self-attack log | Done |
| 4 | fraud-service: rules, outbox, review queue | Next |
| 5 | AI: simulator, model, model-service (parallel track) | Planned |
| 6 | Integration, CI image scan, deployment | Planned |
| 7 | Minimal frontend, demo, report | Planned |

Left out on purpose because of the deadline, and listed as future work: Kafka, a separate
notification service, Prometheus and Grafana, automatic model retraining.
