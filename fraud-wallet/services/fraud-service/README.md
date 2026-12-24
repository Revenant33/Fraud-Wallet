# fraud-service

Fast fraud rules before a transfer, a store of past transfers, model scoring after a transfer, cases and the
analyst review queue. Design: `docs/adr/0005-hybrid-fraud-detection.md`; model contract: `docs/ml/CONTRACT.md`.

Status: skeleton. It starts, migrates its own database (`fraud_db`, role `fraud_svc`) and enforces the shared
secret on `/api/**` and `/internal/**`. The rules check (`POST /internal/check`), the event receiver, the model call and
the review queue are added step by step.

Not routed by the gateway yet; the review endpoints will be added under `/api/review/**` later.

Run the tests (needs Docker for Testcontainers): `mvn verify`.
