# account-service

Owns customers' accounts and balances. First service of the platform.

## API

Public API (will be reached through the gateway):

| Method | Path | Purpose |
| --- | --- | --- |
| `POST` | `/api/accounts` | Open an account. Body: `ownerId` (required), `initialDeposit` (optional) |
| `GET` | `/api/accounts/{id}` | Fetch one account |
| `GET` | `/api/accounts?ownerId=...` | List an owner's accounts |
| `GET` | `/actuator/health` | Health check |

Internal API (for other services, never for customers):

| Method | Path | Purpose |
| --- | --- | --- |
| `POST` | `/internal/accounts/{id}/debit` | Take money out. Body: `operationId`, `amount` |
| `POST` | `/internal/accounts/{id}/credit` | Put money in. Body: `operationId`, `amount` |

Errors use the standard problem-details format (`application/problem+json`):

| Status | When |
| --- | --- |
| `400` | invalid input, with an `errors` map per field |
| `404` | unknown account |
| `409` | valid request, but a business rule forbids it. The `code` field says which: `INSUFFICIENT_FUNDS`, `ACCOUNT_NOT_ACTIVE`, `OPERATION_ID_REUSED` |
| `500` | unexpected, generic message, never a stack trace |

## How money moves safely

Debit and credit are built for callers that talk to us over a network.

- **Idempotency.** Each call carries an `operationId` (any UUID the caller chooses). If the call
  times out, the caller sends the exact same request again. If we already applied it, we answer
  with the original result and `"replayed": true`, and move nothing. Same id with a different
  amount or account is refused.
- **Locking.** The account row is locked while an operation runs, so two requests on the same
  account never interleave. Neither the funds check nor the replay check can be raced.
- **Rules.** The balance never goes negative (checked in the code and by a database constraint).
  A debit needs an `ACTIVE` account. A credit works on a frozen account too, so a refund can
  never be blocked.

Why this design: [docs/adr/0003-idempotent-account-operations.md](../../docs/adr/0003-idempotent-account-operations.md).

## Run it

### With Docker (nothing to install except Docker)

From the repository root:

```bash
docker compose up -d --build account-service
docker compose ps                      # wait for "healthy"
docker compose logs -f account-service # Ctrl+C to stop following
```

The service is published on `http://localhost:8081` (your machine only). Database migrations
run automatically at startup, including on an existing database: Flyway applies only the ones
it has not seen yet.

### Try it

```bash
# open an account with 100.00 on it, and note the "id" in the answer
curl -s -X POST http://localhost:8081/api/accounts \
  -H "Content-Type: application/json" \
  -d '{"ownerId": "11111111-1111-1111-1111-111111111111", "initialDeposit": 100}'

# debit 30.00 (replace ACCOUNT_ID; the operationId is any UUID you invent)
curl -s -X POST http://localhost:8081/internal/accounts/ACCOUNT_ID/debit \
  -H "Content-Type: application/json" \
  -d '{"operationId": "aaaaaaaa-0000-0000-0000-000000000001", "amount": 30.00}'

# run the exact same command again: "replayed": true, and the balance is still 70.00
# change the amount but keep the operationId: 409 OPERATION_ID_REUSED
# debit 500.00 with a new operationId: 409 INSUFFICIENT_FUNDS
```

### From your IDE or Maven

PostgreSQL must be running (`docker compose up -d postgres`). Set the database password
(the value of `ACCOUNT_DB_PASSWORD` in your `.env`) as the `DB_PASSWORD` environment variable,
then run `AccountServiceApplication` or `mvn spring-boot:run`.

## Tests

```bash
mvn verify
```

- `AccountTest`, `AccountOperationServiceTest`, `AccountServiceTest`: unit tests, no Spring, no
  database, milliseconds.
- `AccountApiIntegrationTest`, `AccountOperationApiIntegrationTest`: the real app against a
  throwaway PostgreSQL started by Testcontainers, including the Flyway migrations. The second one
  fires 20 simultaneous debits and 10 simultaneous retries at one account to prove the locking and
  the idempotency. **Docker must be running.**

## Layout

```
src/main/java/com/fraudwallet/account/
├── web/        controllers, request/response DTOs, error handling
├── service/    business logic (knows nothing about HTTP)
├── domain/     entities, repositories, business rules and exceptions
└── config/     beans (Clock)
src/main/resources/db/migration/   Flyway SQL migrations (V1__..., V2__...)
```

To change the database schema, never edit an existing migration: add a new `V3__...sql`.

## Known limitations (on purpose, fixed in phase 3)

These are deliberate: in phase 3 we attack each one first, then fix it, and document both
in `docs/security/`.

1. **No authentication.** Anyone who can reach the port can call every endpoint.
2. **`ownerId` is trusted from the request.** Anyone can list any customer's accounts and
   open accounts in their name (an IDOR: insecure direct object reference).
3. **`initialDeposit` mints money** for any caller. It stands for funds arriving from outside
   the bank; it will be restricted to administrators.
4. **The service port is published directly.** The gateway will go in front and remove it.
5. **The internal endpoints are open.** Anyone who can reach the port can debit any account.
   The gateway will not route `/internal`, and services will have to prove who they are.

## Troubleshooting

| Symptom | Cause and fix |
| --- | --- |
| `Could not find a valid Docker environment` | Docker Desktop is not running. Start it. |
| `client version 1.32 is too old. Minimum supported API version is 1.44` | Testcontainers is older than your Docker Engine. The pom already sets `api.version=1.44` for tests. If it still happens, create the file `.docker-java.properties` in your user folder (`%USERPROFILE%` on Windows) containing `api.version=1.44`. |
| `Could not resolve placeholder 'DB_PASSWORD'` | The `DB_PASSWORD` environment variable is not set (running outside Docker). |
| `password authentication failed for user "account_svc"` | `.env` no longer matches the password PostgreSQL was initialised with. The init script only reads passwords on the very first start. Fix: `docker compose down -v` then `docker compose up -d` (this deletes the data). |
| `port is already allocated` on 8081 | Something else uses the port. Change the left side of `127.0.0.1:8081:8080` in `docker-compose.yml`. |
| `release version 21 not supported` | Your JDK is older than 21. Install JDK 21 or newer. |
