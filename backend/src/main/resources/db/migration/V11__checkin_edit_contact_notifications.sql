-- V11: ticket check-in, organiser-closed booking, event contact details, and attendee
-- notifications about changes to events they booked. Additive and backward compatible:
-- new columns are nullable, the notifications table is new, and the previous release
-- ignores all of it.

-- Set when the event's organiser admits the ticket at the door; a ticket is used once.
ALTER TABLE bookings
  ADD COLUMN checked_in_at DATETIME(6) NULL AFTER ticket_code;

-- booking_closed_at: set when the organiser closes booking by hand (NULL = open until the start).
-- contact_email / contact_phone: optional, shown to attendees for questions about the event.
-- updated_at: last edit by the organiser.
ALTER TABLE events
  ADD COLUMN booking_closed_at DATETIME(6) NULL AFTER ends_at,
  ADD COLUMN contact_email VARCHAR(254) NULL AFTER description,
  ADD COLUMN contact_phone VARCHAR(30) NULL AFTER contact_email,
  ADD COLUMN updated_at DATETIME(6) NULL AFTER created_at;

-- One row per attendee per event change. changes holds a JSON array of
-- {"field": ..., "from": ..., "to": ...} so the interface can show times in local time.
CREATE TABLE notifications (
  id         BIGINT        NOT NULL AUTO_INCREMENT,
  user_id    BIGINT        NOT NULL,
  event_id   BIGINT        NOT NULL,
  kind       VARCHAR(30)   NOT NULL,
  changes    VARCHAR(8000) NOT NULL,
  created_at DATETIME(6)   NOT NULL,
  read_at    DATETIME(6)   NULL,
  PRIMARY KEY (id),
  KEY ix_notifications_user_created (user_id, created_at),
  CONSTRAINT fk_notifications_user FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE,
  CONSTRAINT fk_notifications_event FOREIGN KEY (event_id) REFERENCES events (id),
  CONSTRAINT ck_notifications_kind CHECK (kind IN ('EVENT_UPDATED'))
) ENGINE = InnoDB;
