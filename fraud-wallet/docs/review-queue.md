# The analyst review queue

Why: the rules can HOLD a suspicious transfer before any money moves (ADR 0005), and the model can flag a
completed transfer afterwards. A human decides.

## Flow of a held transfer (RULES case)
1. transaction-service asks fraud-service `POST /internal/check` (now also sending the `transferId`).
2. The rules answer HOLD: fraud-service opens a `RULES` case (status OPEN) and transaction-service puts the
   transfer in `UNDER_REVIEW`. No money has moved.
3. An analyst lists the queue: `GET /api/review/cases?status=OPEN` (through the gateway; role `analyst` only). The list is paginated and filterable, and decided cases stay in it as history: see [analyst-dashboard.md](analyst-dashboard.md).
4. Decision:
   - `POST /api/review/cases/{id}/approve`: fraud-service calls transaction-service
     `POST /internal/transfers/{transferId}/release`; the transfer returns to PENDING (marked RELEASED, so it is
     not checked again), then the debit and the credit run. Case: DISMISSED.
   - `POST /api/review/cases/{id}/reject`: `POST /internal/transfers/{transferId}/reject`; the transfer fails with
     `REJECTED_BY_ANALYST`, no money moves. Case: CONFIRMED_FRAUD.
5. If transaction-service is down, the decision answers 503 and the case stays OPEN: try again. The release and
   reject calls are safe to repeat.

## MODEL cases
Opened by the scoring job when the score is at least 0.80 (the transfer already completed). The decision is only
recorded (approve = legitimate, reject = confirmed fraud). Refunding a confirmed fraud is not built.

## Rules of the API
- Only the `analyst` role (checked at the gateway and again in fraud-service): others get 403.
- A case can be decided once; a second decision is 409 `CASE_ALREADY_DECIDED`.
- `/internal/**` needs the shared secret and is not reachable through the gateway.

## Try it
```bash
# alice sends 3000 to a new account -> status UNDER_REVIEW (see the live test in the README)
AN=$(curl -s -d "grant_type=password&client_id=fraud-wallet-web&username=analyst1&password=analyst123" \
  http://localhost:8180/realms/fraud-wallet/protocol/openid-connect/token | python -c "import sys,json;print(json.load(sys.stdin)['access_token'])")
curl -s -H "Authorization: Bearer $AN" "http://localhost:8080/api/review/cases?status=OPEN"
curl -s -X POST -H "Authorization: Bearer $AN" http://localhost:8080/api/review/cases/<case id>/approve
```
