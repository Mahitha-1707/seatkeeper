-- V2: optional event details for the event list, event page and organiser dashboard.
-- Additive and backward compatible: every new column is nullable or has a default, so
-- existing events keep working and the previous app version can run against this schema.

ALTER TABLE events
  ADD COLUMN starts_at   DATETIME(6)  NULL AFTER capacity,
  ADD COLUMN venue       VARCHAR(200) NULL AFTER starts_at,
  ADD COLUMN is_online   BOOLEAN      NOT NULL DEFAULT FALSE AFTER venue,
  ADD COLUMN description VARCHAR(2000) NULL AFTER is_online;

-- Supports "upcoming events first" ordering.
CREATE INDEX ix_events_starts_at ON events (starts_at);
