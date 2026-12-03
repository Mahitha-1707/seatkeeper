-- V9: an optional event category, chosen by the organiser. It only selects the poster artwork
-- the interface draws for the event. NULL means uncategorised; existing events stay NULL.
-- Additive and backward compatible: the previous app version ignores the column.

ALTER TABLE events
  ADD COLUMN category VARCHAR(20) NULL AFTER description,
  ADD CONSTRAINT ck_events_category
    CHECK (category IS NULL OR category IN ('WORKSHOP', 'CODING', 'CONCERT', 'TALK', 'FILM'));
