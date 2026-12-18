# Self-attack log

Date: 2026-12-18. Stack: Keycloak, API gateway, account-service, transaction-service (all in Docker Compose).
Method: we played the attacker against our own system using `curl` through the gateway
(`localhost:8080`), with tokens for two customers, alice and bob. Alice owns account A, bob owns account B.
No code was changed during the run. Results are what the system actually answered.

## Results

| # | Attack | Expected | Actual | What stops it |
|---|--------|----------|--------|---------------|
| 1 | Create a transfer with no token | refused | 401 | Gateway checks the JWT on every request |
| 2 | Send a garbage token | refused | 401 | Gateway verifies the token's signature with Keycloak's keys |
| 3 | Bob spends from alice's account (IDOR) | refused, no hint the account exists | 404 | transaction-service asks account-service who owns the source account |
| 4 | Bob sends forged `X-User-Id` / `X-Internal-Auth` headers pretending to be alice | still treated as bob | 404 | Gateway deletes client-sent identity headers and sets its own from the verified token |
| 5 | Identity headers with no token at all | refused | 401 | Same token check; the headers alone prove nothing |
| 6 | Replay the same transfer request | one transfer only | 201, then 200 with the same transfer | Idempotency key: the retry returns the stored transfer, no second debit |
| 7 | Reuse the key with a different amount | refused | 409 | The service compares the request with the stored one |
| 8 | Negative amount | refused | 400 | Input validation |
| 9 | Transfer from an account to itself | refused | 400 | Input validation |
| 10 | Overdraft (999 999 from a 100 balance) | no money moves | 201 with `status: FAILED`, `failureCode: INSUFFICIENT_FUNDS` | account-service rejects the debit; the transfer is recorded as failed |
| 11 | Call `/internal/...` through the gateway | no access | 404 | The gateway has no route to internal endpoints |
| 12 | Unknown field in the body (`status: COMPLETED`) | refused | 400 | Strict JSON parsing rejects unknown fields (mass assignment) |
| 13 | Send 12 transfer creations in one minute | limited | first 10 passed (201), 11 and 12 got 429 | Per-user rate limit at the gateway (10 transfers/min) |
| 14 | Call account-service directly from inside the network, no secret | refused | 401 | account-service requires the shared secret on `/api/**` and `/internal/**` |

Notes:
- Attack 4: the 404 (not a 401) is the proof. The request was treated as bob's, so alice's account looked non-existent.
- Attack 10: the HTTP answer is 201 because the transfer was accepted and recorded; its final state is `FAILED`. The balances did not change.
- Attacks 3 and 11 answer 404 on purpose, so an attacker cannot tell "not yours" from "does not exist".

## Known weaknesses (not fixed, to state in the report)

1. **Shared secret.** Services trust the identity headers because they carry a shared secret. If the secret leaks,
   anyone who can reach a service inside the network could forge an identity. A stronger design has every service validate
   the JWT itself.
2. **Rate limits are in memory** and per gateway instance. With several gateways the limits would not be shared (a shared store such as Redis is needed).
3. **Keycloak runs in `start-dev` mode** (no HTTPS, embedded database). Fine for the demo, not for production.
4. **Tokens cannot be revoked** before they expire (about 5 minutes).
5. **Login brute force** is handled by Keycloak's brute-force protection, not by our gateway, because logins go to Keycloak directly. We did not attack it in this run.
6. **No fraud checks yet.** Business-level abuse (for example many small transfers to drain an account) is the job of the fraud-service, built in week 2.

## Not tested yet

- Expired token (needs waiting about 5 minutes).
- A token with the wrong issuer or a tampered payload.
- Role-based access for analyst endpoints (they do not exist yet).
