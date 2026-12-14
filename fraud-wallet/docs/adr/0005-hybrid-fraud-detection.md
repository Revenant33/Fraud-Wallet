# ADR 0005: Hybrid fraud detection (fast rules before, model after)

Status: accepted (2026-12-14)

## Context

The first design put the whole fraud check, including the machine-learning model, in the middle of the transfer: the transfer waited for fraud-service, which waited for the model service. Our supervisor pointed out that this can stall the user and couples every transfer to the availability of the AI service, and that fraud analysis is often done after the transaction.

Real systems do both. Instant payments and card authorizations need a fast decision before money moves, because an instant transfer is very hard to recover. Deeper monitoring and investigation happen afterwards.

## Decision

Split the check in two:

1. **Before the transfer (synchronous, rules only).** transaction-service calls `POST /check` on fraud-service with a short timeout (about 300 ms). fraud-service applies cheap rules (amount limit, blocklist, velocity from its own table). Answer: `ALLOW`, `HOLD` (the transfer becomes `UNDER_REVIEW`) or `BLOCK` (the transfer fails with `FRAUD_BLOCKED`). If fraud-service does not answer in time, the transfer is **allowed and marked unchecked**, and the asynchronous path covers it.
2. **After the transfer (asynchronous, model).** When a transfer reaches `COMPLETED`, transaction-service writes an outbox row in the same database transaction. A scheduled poller sends pending outbox rows to fraud-service over HTTP (at least once). fraud-service stores the transfer (idempotent on the transfer id), computes the features, calls model-service, and if the score is high opens a case for the analyst and may freeze the account through account-service.

## Consequences

- The model service can be slow or down without affecting transfers.
- In the asynchronous path the money has already moved. A detected fraud leads to a freeze and an investigation, not prevention. This trade-off (speed against prevention) must be stated in the report.
- The outbox now has a real purpose. Kafka is **not** used: an HTTP poller gives the same delivery guarantee for this project with far less operational weight. Kafka is listed as future work.
- Model features use only the current transfer and the user's past transfers held by fraud-service (no balance), so training and serving can be kept identical.
- The `UNDER_REVIEW` state and the analyst's approve and reject endpoints stay, now fed by rule hits and by asynchronous model alerts.

## Alternatives considered

- **Everything before the transfer:** prevents more fraud but is slow and couples transfers to the AI service.
- **Everything after the transfer:** fastest and most decoupled, but obvious fraud would always be allowed through first.
