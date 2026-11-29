-- V3: lets the cleanup worker materialise expired holds as status 'EXPIRED'.
-- Inventory never depends on this column being up to date: availability already
-- ignores any hold whose expires_at is at or before database time (G2).

ALTER TABLE holds DROP CHECK ck_holds_status;
ALTER TABLE holds ADD CONSTRAINT ck_holds_status
  CHECK (status IN ('HELD', 'CONFIRMED', 'CANCELLED', 'EXPIRED'));

-- Lets the worker find overdue HELD rows across all events without a full scan.
CREATE INDEX ix_holds_status_expiry ON holds (status, expires_at);
