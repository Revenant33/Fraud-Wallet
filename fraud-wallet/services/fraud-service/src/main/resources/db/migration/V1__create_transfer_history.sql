-- Completed transfers as fraud-service knows them. This is the only data the features are
-- computed from (docs/ml/CONTRACT.md): fraud-service never reads another service's database.
--
-- "sender" and "recipient" in the contract are the source and destination ACCOUNT ids.
-- The primary key is the transfer id, so receiving the same event twice (the outbox delivers
-- at least once) stores it only once.
CREATE TABLE transfer_history (
    transfer_id     UUID           PRIMARY KEY,
    from_account_id UUID           NOT NULL,
    to_account_id   UUID           NOT NULL,
    amount          NUMERIC(19, 2) NOT NULL CHECK (amount > 0),
    occurred_at     TIMESTAMPTZ    NOT NULL,   -- when the transfer completed (UTC)
    received_at     TIMESTAMPTZ    NOT NULL DEFAULT now(),
    CHECK (from_account_id <> to_account_id)
);

-- The velocity and "same recipient" features look up one account over a time window.
CREATE INDEX idx_transfer_history_from_time ON transfer_history (from_account_id, occurred_at);
CREATE INDEX idx_transfer_history_to_time   ON transfer_history (to_account_id, occurred_at);
