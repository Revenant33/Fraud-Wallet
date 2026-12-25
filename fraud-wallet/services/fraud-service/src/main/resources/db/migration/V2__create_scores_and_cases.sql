-- What the model said about each completed transfer, and the cases an analyst must look at.

-- One score per transfer. The features and the reasons are stored as sent and received (JSON),
-- so a decision can always be explained later (audit trail).
CREATE TABLE transfer_scores (
    transfer_id   UUID          PRIMARY KEY REFERENCES transfer_history (transfer_id),
    score         NUMERIC(5, 4) NOT NULL CHECK (score >= 0 AND score <= 1),
    model_version VARCHAR(64)   NOT NULL,
    features      TEXT          NOT NULL,
    reasons       TEXT          NOT NULL,
    scored_at     TIMESTAMPTZ   NOT NULL
);

-- A case is a transfer an analyst must decide on. It comes from the model (a high score) or,
-- later, from the rules (a transfer held for review). No foreign key to transfer_history on
-- purpose: a held transfer has not completed, so it is not in the history.
CREATE TABLE fraud_cases (
    id          UUID          PRIMARY KEY,
    transfer_id UUID          NOT NULL UNIQUE,
    source      VARCHAR(16)   NOT NULL CHECK (source IN ('MODEL', 'RULES')),
    status      VARCHAR(16)   NOT NULL CHECK (status IN ('OPEN', 'CONFIRMED_FRAUD', 'DISMISSED')),
    score       NUMERIC(5, 4) CHECK (score IS NULL OR (score >= 0 AND score <= 1)),
    summary     VARCHAR(500)  NOT NULL,
    created_at  TIMESTAMPTZ   NOT NULL,
    decided_at  TIMESTAMPTZ,
    decided_by  UUID
);

CREATE INDEX idx_fraud_cases_status ON fraud_cases (status, created_at);
