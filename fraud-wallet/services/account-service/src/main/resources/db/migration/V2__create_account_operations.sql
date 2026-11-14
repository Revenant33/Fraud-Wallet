-- One row per successful debit or credit.
-- The primary key is the idempotency key chosen by the caller: the database itself
-- guarantees that one operation id can be recorded only once.
-- Existing migrations (V1) are never edited; schema changes are always a new version.

CREATE TABLE account_operations (
    operation_id   UUID           PRIMARY KEY,
    account_id     UUID           NOT NULL REFERENCES accounts (id),
    type           VARCHAR(8)     NOT NULL,
    amount         NUMERIC(19, 2) NOT NULL,
    balance_after  NUMERIC(19, 2) NOT NULL,
    created_at     TIMESTAMPTZ    NOT NULL,

    CONSTRAINT ck_account_operations_type CHECK (type IN ('DEBIT', 'CREDIT')),
    CONSTRAINT ck_account_operations_amount_positive CHECK (amount > 0),
    CONSTRAINT ck_account_operations_balance_non_negative CHECK (balance_after >= 0)
);

CREATE INDEX idx_account_operations_account_id ON account_operations (account_id, created_at);
