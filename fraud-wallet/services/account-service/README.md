# account-service

Owns customers' accounts and balances. First service of the platform (phase 1).

## API

| Method | Path | Purpose |
| --- | --- | --- |
| `POST` | `/api/accounts` | Open an account. Body: `ownerId` (required), `initialDeposit` (optional) |
| `GET` | `/api/accounts/{id}` | Fetch one account |
| `GET` | `/api/accounts?ownerId=...` | List an owner's accounts |
| `GET` | `/actuator/health` | Health check |

Errors use the standard problem-details format (`application/problem+json`):
`400` for invalid input (with an `errors` map per field), `404` for an unknown account,
`500` generic. Responses never contain stack traces.

## Run it

### With Docker (nothing to install except Docker)

From the repository root:

```bash
docker compose up -d --build account-service
docker compose ps                      # wait for "healthy"
docker compose logs -f account-service # Ctrl+C to stop following
```

The service is published on `http://localhost:8081` (your machine only).

### Try it

```bash
# open an account with 250.50 on it
curl -s -X POST http://localhost:8081/api/accounts \
  -H "Content-Type: application/json" \
  -d '{"ownerId": "11111111-1111-1111-1111-111111111111", "initialDeposit": 250.50}'

# list that owner's accounts
curl -s "http://localhost:8081/api/accounts?ownerId=11111111-1111-1111-1111-111111111111"

# an invalid request
curl -s -X POST http://localhost:8081/api/accounts \
  -H "Content-Type: application/json" -d '{"initialDeposit": -5}'
```

### From your IDE or Maven

PostgreSQL must be running (`docker compose up -d postgres`). Set the database password
(the value of `ACCOUNT_DB_PASSWORD` in your `.env`) as the `DB_PASSWORD` environment variable,
then run `AccountServiceApplication` or `mvn spring-boot:run`.

## Tests

```bash
mvn verify
```

- `AccountServiceTest`: unit tests, no Spring, no database, milliseconds.
- `AccountApiIntegrationTest`: the real app against a throwaway PostgreSQL started by
  Testcontainers, including the Flyway migration. **Docker must be running.**

## Layout

```
src/main/java/com/fraudwallet/account/
├── web/        controller, request/response DTOs, error handling
├── service/    business logic (knows nothing about HTTP)
├── domain/     Account entity, repository, exceptions
└── config/     beans (Clock)
src/main/resources/db/migration/   Flyway SQL migrations (V1__...)
```

To change the database schema, never edit an existing migration: add a new `V2__...sql`.

## Known limitations (on purpose, fixed in phase 3)

These are deliberate: in phase 3 we attack each one first, then fix it, and document both
in `docs/security/`.

1. **No authentication.** Anyone who can reach the port can call every endpoint.
2. **`ownerId` is trusted from the request.** Anyone can list any customer's accounts and
   open accounts in their name (an IDOR: insecure direct object reference).
3. **`initialDeposit` mints money** for any caller. It stands for funds arriving from outside
   the bank; it will be restricted to administrators.
4. **The service port is published directly.** Phase 2 puts the gateway in front and removes it.

## Troubleshooting

| Symptom | Cause and fix |
| --- | --- |
| `Could not find a valid Docker environment` | Docker Desktop is not running. Start it. |
| `client version 1.32 is too old. Minimum supported API version is 1.44` | Testcontainers is older than your Docker Engine. The pom already sets `api.version=1.44` for tests. If it still happens, create the file `.docker-java.properties` in your user folder (`%USERPROFILE%` on Windows) containing `api.version=1.44`. |
| `Could not resolve placeholder 'DB_PASSWORD'` | The `DB_PASSWORD` environment variable is not set (running outside Docker). |
| `password authentication failed for user "account_svc"` | `.env` no longer matches the password PostgreSQL was initialised with. The init script only reads passwords on the very first start. Fix: `docker compose down -v` then `docker compose up -d` (this deletes the data). |
| `port is already allocated` on 8081 | Something else uses the port. Change the left side of `127.0.0.1:8081:8080` in `docker-compose.yml`. |
| `release version 21 not supported` | Your JDK is older than 21. Install JDK 21, or set `<java.version>17</java.version>` in `pom.xml`. |
