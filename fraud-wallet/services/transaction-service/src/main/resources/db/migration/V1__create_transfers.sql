-- A transfer is a long-lived record that moves through states while we talk to account-service.
CREATE TABLE transfers (
    id               UUID          PRIMARY KEY,
    -- Chosen by the client. UNIQUE is what makes "create transfer" safe to retry.
    idempotency_key  VARCHAR(64)   NOT NULL UNIQUE,
    from_account_id  UUID          NOT NULL,
    to_account_id    UUID          NOT NULL,
    amount           NUMERIC(19,2) NOT NULL,
    status           VARCHAR(16)   NOT NULL,
    -- Why a transfer ended in FAILED (machine-readable), e.g. INSUFFICIENT_FUNDS.
    failure_code     VARCHAR(64),
    -- Last technical problem seen while processing. For operators, never shown to clients.
    last_error       VARCHAR(500),
    attempts         INTEGER       NOT NULL DEFAULT 0,
    created_at       TIMESTAMPTZ   NOT NULL,
    updated_at       TIMESTAMPTZ   NOT NULL,
    version          BIGINT        NOT NULL DEFAULT 0,

    CONSTRAINT transfers_amount_positive CHECK (amount > 0),
    CONSTRAINT transfers_different_accounts CHECK (from_account_id <> to_account_id),
    CONSTRAINT transfers_status_valid CHECK (status IN ('PENDING', 'DEBITED', 'COMPLETED', 'REFUNDING', 'FAILED'))
);

-- Phase 4 will look for transfers stuck in a non-final state.
CREATE INDEX idx_transfers_status ON transfers (status);
CREATE INDEX idx_transfers_from_account ON transfers (from_account_id);
