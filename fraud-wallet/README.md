# Fraud Wallet

A mini online-banking platform whose core is **fraud detection on transfers**.
Spring Boot microservices, Keycloak security, Kafka events, a trained fraud model,
Docker, CI/CD and monitoring. End-of-year project, built solo over 6 to 8 weeks.

> Status: **Phase 2b (account-service + transaction-service)**. See `docs/` for the project brief and ADRs.

## Repository layout

```
fraud-wallet/
├── services/
│   ├── api-gateway/            Spring Cloud Gateway, the only public entry
│   ├── account-service/        customers, accounts, balances
│   ├── transaction-service/    transfers, idempotency, saga, outbox
│   ├── fraud-service/          rules + model call, decision, review queue
│   └── notification-service/   Kafka consumer: alerts and audit trail
├── ml-trainer/                 Python: train, evaluate, export the model
├── frontend/                   React app (last phase)
├── infra/
│   ├── postgres/init/          creates one database + one role per service
│   └── monitoring/             Prometheus and Grafana config (later)
├── docs/
│   ├── adr/                    Architecture Decision Records
│   ├── architecture/           diagrams
│   └── security/               threat model, scan reports, self-attack log
├── .github/workflows/          CI pipeline
├── docker-compose.yml          local platform (grows phase by phase)
└── .env.example                template for local secrets (copy to .env)
```

## Quick start (Phase 0)

Requirements: Docker with Compose v2. Nothing else is needed yet.

```bash
cp .env.example .env          # then edit the passwords
docker compose up -d          # starts PostgreSQL
docker compose ps             # wait until it shows "healthy"
```

Check that the four databases exist:

```bash
docker compose exec postgres psql -U postgres -c "\l"
```

You should see `account_db`, `transaction_db`, `fraud_db` and `notification_db`.

Stop everything (data is kept in a Docker volume):

```bash
docker compose down
```

Wipe the data too, so the init script runs again from scratch:

```bash
docker compose down -v
```

## Run the first service (Phase 1)

```bash
docker compose up -d --build account-service
curl http://localhost:8081/actuator/health
```

See [services/account-service/README.md](services/account-service/README.md) for the API,
the tests and troubleshooting.

## Run the transfer service (Phase 2b)

```bash
docker compose up -d --build            # postgres, account-service, transaction-service
docker compose ps                       # wait until all three are "healthy"
```

`transaction-service` listens on `http://localhost:8082` and moves money by calling
`account-service`. See [services/transaction-service/README.md](services/transaction-service/README.md)
for the API, how it survives a failing account-service, and a hands-on exercise.

## Working rules

See [CONTRIBUTING.md](CONTRIBUTING.md): branching, commit messages, and the
definition of done for each change.

## Roadmap

| Phase | Weeks | Content |
| --- | --- | --- |
| 0 | W1 | Framing, repo, Compose + PostgreSQL, minimal CI |
| 1 | W1-W2 | First Spring Boot service, tests, Docker |
| 2 | W2-W3 | 2a idempotent account operations, 2b transfers + resilience, 2c gateway |
| 3 | W3-W4 | Keycloak, RBAC, self-attack |
| 4 | W4-W5 | Kafka, outbox, saga |
| 5 | W5-W6 | Model training, serving, retraining |
| 6 | W6-W7 | CI/CD, monitoring, deployment |
| 7 | W7-W8 | React frontend, ZAP, load test, report, demo |
