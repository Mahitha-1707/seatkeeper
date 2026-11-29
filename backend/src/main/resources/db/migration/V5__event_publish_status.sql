-- V5: events have a lifecycle. Only PUBLISHED events are listed to attendees and can be held.
-- Existing events become PUBLISHED, so nothing that is visible today disappears.
-- The column default stays PUBLISHED so the previous app version (which inserts without a
-- status) keeps creating visible events if it runs against this schema during a rollback.
-- The current app always sets the status explicitly and creates new events as DRAFT.

ALTER TABLE events
  ADD COLUMN status       VARCHAR(20) NOT NULL DEFAULT 'PUBLISHED' AFTER capacity,
  ADD COLUMN published_at DATETIME(6) NULL AFTER status,
  ADD CONSTRAINT ck_events_status CHECK (status IN ('DRAFT', 'PUBLISHED'));

UPDATE events SET published_at = created_at WHERE status = 'PUBLISHED' AND published_at IS NULL;

CREATE INDEX ix_events_status ON events (status);
