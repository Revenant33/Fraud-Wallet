-- Outbox (ADR 0005): events to deliver to fraud-service. A row is written in the SAME database
-- transaction as the change it describes (a transfer becoming COMPLETED), so either both are
-- saved or neither is. A background poller then delivers the rows and marks them delivered.
-- Delivery is "at least once": the receiver ignores an event it already has.
CREATE TABLE outbox_events (
    id            UUID         PRIMARY KEY,
    event_type    VARCHAR(64)  NOT NULL,
    transfer_id   UUID         NOT NULL,
    payload       TEXT         NOT NULL,
    created_at    TIMESTAMPTZ  NOT NULL,
    delivered_at  TIMESTAMPTZ,
    attempts      INTEGER      NOT NULL DEFAULT 0,
    last_error    VARCHAR(500),

    CONSTRAINT outbox_one_event_per_transfer UNIQUE (event_type, transfer_id)
);

-- The poller only looks at what is not delivered yet.
CREATE INDEX idx_outbox_pending ON outbox_events (created_at) WHERE delivered_at IS NULL;
