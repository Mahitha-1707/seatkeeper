-- V12: price per seat in whole rupees, collected at the venue (the app takes no payments).
-- 0 means free. The default keeps the previous release's inserts working.
ALTER TABLE events
  ADD COLUMN price INT NOT NULL DEFAULT 0 AFTER capacity,
  ADD CONSTRAINT ck_events_price CHECK (price BETWEEN 0 AND 100000);

-- Example prices for the events that already exist; organisers can change them with Edit.
UPDATE events SET price = ELT(1 + MOD(id - 1, 4), 500, 1000, 750, 250);
