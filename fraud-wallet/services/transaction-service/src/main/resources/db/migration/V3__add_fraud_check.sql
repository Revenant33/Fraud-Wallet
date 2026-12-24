-- Fraud check before a transfer (ADR 0005).
-- A held transfer waits in the new status UNDER_REVIEW, and every transfer remembers what the
-- check said: ALLOW, HOLD, BLOCK, UNCHECKED (fraud-service did not answer), RELEASED (an analyst
-- approved it). NULL means "not checked yet", which is also how rows from before this migration look.
ALTER TABLE transfers DROP CONSTRAINT transfers_status_valid;
ALTER TABLE transfers ADD CONSTRAINT transfers_status_valid
    CHECK (status IN ('PENDING', 'DEBITED', 'COMPLETED', 'REFUNDING', 'FAILED', 'UNDER_REVIEW'));

ALTER TABLE transfers ADD COLUMN fraud_check VARCHAR(16);
ALTER TABLE transfers ADD CONSTRAINT transfers_fraud_check_valid
    CHECK (fraud_check IS NULL OR fraud_check IN ('ALLOW', 'HOLD', 'BLOCK', 'UNCHECKED', 'RELEASED'));
