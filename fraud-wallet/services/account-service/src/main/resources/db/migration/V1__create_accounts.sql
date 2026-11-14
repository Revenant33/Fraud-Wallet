-- Accounts owned by customers.
-- Money is NUMERIC(19, 2): exact decimal arithmetic, never floating point.
-- Business rules are also enforced here, so a bug in the code cannot corrupt the data.

CREATE TABLE accounts (
    id              UUID           PRIMARY KEY,
    owner_id        UUID           NOT NULL,
    account_number  VARCHAR(20)    NOT NULL,
    currency        VARCHAR(3)     NOT NULL,
    balance         NUMERIC(19, 2) NOT NULL,
    status          VARCHAR(16)    NOT NULL,
    created_at      TIMESTAMPTZ    NOT NULL,
    version         BIGINT         NOT NULL,

    CONSTRAINT uq_accounts_account_number UNIQUE (account_number),
    CONSTRAINT ck_accounts_balance_non_negative CHECK (balance >= 0),
    CONSTRAINT ck_accounts_status CHECK (status IN ('ACTIVE', 'FROZEN', 'CLOSED')),
    CONSTRAINT ck_accounts_currency CHECK (currency ~ '^[A-Z]{3}$')
);

CREATE INDEX idx_accounts_owner_id ON accounts (owner_id);
