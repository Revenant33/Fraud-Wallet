# transaction-service

Moves money between accounts. It owns the transfers (their state and history) and calls
`account-service` to change the balances. It must keep working correctly when that service is
slow, down, or answers twice.

## API

| Method | Path | Purpose |
| --- | --- | --- |
| `POST` | `/api/transfers` | Create a transfer, or resume it. Header `Idempotency-Key` (required, 1-64 chars). Body: `fromAccountId`, `toAccountId`, `amount` |
| `GET` | `/api/transfers/{id}` | Fetch one transfer |
| `GET` | `/actuator/health` | Health check |

`POST` answers `201` for a new transfer and `200` when the key was already known. In both cases
read `status` in the body.

| Status | Meaning |
| --- | --- |
| `COMPLETED` | Done: debited and credited. Final. |
| `FAILED` | Did not happen (`failureCode` says why, e.g. `INSUFFICIENT_FUNDS`). If a debit had been taken, it was refunded. Final. |
| `PENDING` | Not debited yet: account-service could not be reached. Repeat the request later. |
| `DEBITED` | Money left the source, credit not confirmed yet. Repeat the request later. |
| `REFUNDING` | The credit was refused and the refund is not confirmed yet. Repeat the request later. |

```
PENDING --debit ok--> DEBITED --credit ok--> COMPLETED
   |                     |
   | debit refused       | credit refused
   v                     v
 FAILED <--refund ok-- REFUNDING
```

Errors use problem details (`application/problem+json`): `400` invalid input or missing header,
`404` unknown transfer, `409` with a `code` (`IDEMPOTENCY_KEY_REUSED`, `CONCURRENT_UPDATE`),
`500` generic.

## How it survives a failing account-service

| Protection | Setting (`application.yml`, `accounts.*`) | Effect |
| --- | --- | --- |
| Timeouts | connect 1 s, read 2 s | No call waits forever |
| Retry | 3 attempts, 200 ms then 400 ms | Absorbs brief glitches |
| Circuit breaker | opens at 50% failures over the last 10 calls (min 5), open 10 s | Fails immediately while the service is clearly down, then probes |
| Idempotent steps | operation ids derived from the transfer id | A repeated debit or credit moves nothing |
| Stored state | `transfers.status` | A stopped transfer is resumed from where it stopped |

Only "I don't know what happened" failures are retried or counted by the breaker. A clear "no"
(not enough money, unknown account) is final. Details and reasoning:
[docs/adr/0004-orchestrated-resumable-transfers.md](../../docs/adr/0004-orchestrated-resumable-transfers.md).

## Run it

From the repository root:

```bash
docker compose up -d --build
docker compose ps          # wait until postgres, account-service and transaction-service are healthy
```

The service is on `http://localhost:8082` (your machine only).

## Exercise: break account-service on purpose

Use Git Bash. Create two accounts and a first transfer:

```bash
A=$(curl -s -X POST http://localhost:8081/api/accounts -H "Content-Type: application/json" -d '{"ownerId":"11111111-1111-1111-1111-111111111111","initialDeposit":100}' | grep -o '"id":"[^"]*"' | cut -d'"' -f4)
B=$(curl -s -X POST http://localhost:8081/api/accounts -H "Content-Type: application/json" -d '{"ownerId":"22222222-2222-2222-2222-222222222222"}' | grep -o '"id":"[^"]*"' | cut -d'"' -f4)
curl -s -X POST http://localhost:8082/api/transfers -H "Content-Type: application/json" -H "Idempotency-Key: demo-1" -d "{\"fromAccountId\":\"$A\",\"toAccountId\":\"$B\",\"amount\":30.00}"
```

1. **Normal case.** `status` is `COMPLETED`. Check `curl -s http://localhost:8081/api/accounts/$A` (70.00) and `$B` (30.00).
2. **Replay.** Run the same transfer command again: `200`, same `id`, balances unchanged.
3. **Take account-service down.** `docker compose stop account-service`, then send a transfer with a new key (`demo-2`). It comes back in a few seconds with `status: PENDING`.
4. **Watch the breaker.** Send `demo-3` as well, then run `docker compose logs transaction-service | grep -i circuit`: you will see `CLOSED to OPEN`. From now on new transfers answer instantly, without trying the network.
5. **Bring it back.** `docker compose start account-service`, wait about 10 seconds (the breaker is open for 10 s, then probes), and send `demo-2` again with the same body. The same transfer `id` comes back `COMPLETED`.
6. **Prove nothing was debited twice.** Account `$A` should hold exactly 100 - 30 - (demo-2 amount) - (demo-3 amount, once you resend it too).

Questions to answer in your notes: why does a `PENDING` transfer not get refunded? What would
happen if the retry used a new random operation id each time?

## Tests

```bash
mvn verify
```

- `TransferTest`: the state machine, no Spring.
- `TransferServiceTest`: every way a transfer can end, with mocks. No network, no database.
- `AccountClientTest`: the real HTTP client, retry, timeouts and breaker against a fake account
  service that listens on a local port (`support/FakeAccountService`).
- `TransferApiIntegrationTest`: the whole service with a real PostgreSQL (Testcontainers) and the
  fake account service: happy path, replay, refusal, refund, outage then resume. **Docker must be running.**

## Layout

```
src/main/java/com/fraudwallet/transaction/
├── web/        controller, DTOs, error handling
├── service/    TransferService (the steps), operation ids
├── client/     AccountClient: the only code that talks to account-service
├── domain/     Transfer (state machine), repository, exceptions
└── config/     HTTP client, circuit breaker, retry, Clock
```

## Known limitations (on purpose)

1. **No authentication.** Anyone who can reach the port can move money between any accounts,
   including accounts they do not own. Phase 3.
2. **No automatic recovery.** A transfer left `PENDING`/`DEBITED` waits until the same request is
   repeated. A background job and Kafka (phase 4) will resume them.
3. **No fraud check yet.** It will sit between "create" and "debit" (phases 4 and 5).
4. **A refused refund stays `REFUNDING`** and needs a human.
5. **Service name resolution** is cached by the JVM; the Dockerfile shortens it to 5 s so a
   restarted account-service is found again quickly.
6. **The port is published directly.** The gateway (phase 2c) removes that.

## Troubleshooting

| Symptom | Cause and fix |
| --- | --- |
| Every transfer stays `PENDING` | account-service is not reachable. `docker compose ps`, and check `ACCOUNTS_BASE_URL` (inside Compose it is `http://account-service:8080`). |
| `lastError` mentions `Circuit breaker` in the logs | The breaker is open after repeated failures. Fix the cause, wait 10 s, repeat the request. |
| `409 CONCURRENT_UPDATE` | Two requests handled the same transfer at the same instant. Repeat the request. |
| `password authentication failed for user "transaction_svc"` | See the same entry in the account-service README (`docker compose down -v`). |
| Other Docker / Testcontainers problems | Same as account-service README. |
