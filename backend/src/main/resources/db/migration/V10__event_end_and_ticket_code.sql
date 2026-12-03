-- V10: an optional end time for events, and an entry code for each booking's ticket.
-- Additive and backward compatible: both columns are nullable, so the previous release
-- keeps working against this schema and existing rows need no backfill.

ALTER TABLE events
  ADD COLUMN ends_at DATETIME(6) NULL AFTER starts_at;

-- Random code printed on the downloadable ticket (text and QR) and checked at entry by the
-- event's organiser. Written on the first download, so confirming a booking is unchanged.
ALTER TABLE bookings
  ADD COLUMN ticket_code CHAR(14) NULL AFTER status,
  ADD CONSTRAINT uq_bookings_ticket_code UNIQUE (ticket_code);
