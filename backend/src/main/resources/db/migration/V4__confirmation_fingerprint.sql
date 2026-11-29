-- V4: idempotency records are scoped to (user, operation, key) and carry a request fingerprint (G3).
-- Existing rows are backfilled: every stored row so far is a hold confirmation, whose request is
-- fully identified by the hold id, so its fingerprint is SHA-256('CONFIRM_HOLD:' + hold_id).

ALTER TABLE confirmations
  ADD COLUMN operation    VARCHAR(32) NOT NULL DEFAULT 'CONFIRM_HOLD' AFTER idempotency_key,
  ADD COLUMN request_hash CHAR(64)    NULL AFTER operation;

UPDATE confirmations
SET request_hash = SHA2(CONCAT('CONFIRM_HOLD:', hold_id), 256)
WHERE request_hash IS NULL;

ALTER TABLE confirmations MODIFY request_hash CHAR(64) NOT NULL;

-- Add the new key first so an index with user_id leftmost always exists for fk_confirmations_user.
ALTER TABLE confirmations ADD CONSTRAINT uq_confirmations_user_op_key UNIQUE (user_id, operation, idempotency_key);
ALTER TABLE confirmations DROP INDEX uq_confirmations_user_key;
