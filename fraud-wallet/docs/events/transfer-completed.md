# Event: transfer completed (transaction-service to fraud-service)

Sent through the outbox (ADR 0005): written in the same database transaction as the transfer becoming
`COMPLETED`, delivered later by a poller, at least once. fraud-service ignores an event it already has
(the transfer id is its primary key).

`POST /internal/events/transfer-completed` with header `X-Internal-Auth` (the shared secret).

```json
{
  "schemaVersion": 1,
  "transferId": "3f1c...",
  "fromAccountId": "a56a...",
  "toAccountId": "bce0...",
  "amount": 75.00,
  "occurredAt": "2026-12-24T10:40:12.097684314Z"
}
```

- `occurredAt` is when the transfer completed (UTC). It is the `t` of the feature definitions in `docs/ml/CONTRACT.md`.
- Answer: `200 {"stored": true}` for a new event, `200 {"stored": false}` for one already known.
- `400` means the event is invalid and will never be accepted: the poller records the failure, keeps the
  event in the outbox for a human, and carries on with the next one. Any other failure (network, 5xx) is
  retried later, and the poller stops its round so order is kept.
- Only completed transfers are sent. Held, blocked and failed transfers are not part of the history.
