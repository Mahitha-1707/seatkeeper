-- V1: core schema. All timestamps are DATETIME(6) holding UTC values
-- written from UTC_TIMESTAMP(6) on the database server.

CREATE TABLE users (
  id            BIGINT       NOT NULL AUTO_INCREMENT,
  email         VARCHAR(254) NOT NULL,
  display_name  VARCHAR(100) NOT NULL,
  password_hash VARCHAR(100) NOT NULL,
  role          VARCHAR(20)  NOT NULL DEFAULT 'USER',
  created_at    DATETIME(6)  NOT NULL,
  PRIMARY KEY (id),
  CONSTRAINT uq_users_email UNIQUE (email),
  CONSTRAINT ck_users_role CHECK (role IN ('USER', 'ORGANISER'))
) ENGINE = InnoDB;

-- Opaque bearer tokens. Only the SHA-256 hash of a token is stored.
-- Kept in MySQL so every backend instance can authenticate every request.
CREATE TABLE auth_tokens (
  token_hash CHAR(64)    NOT NULL,
  user_id    BIGINT      NOT NULL,
  created_at DATETIME(6) NOT NULL,
  expires_at DATETIME(6) NOT NULL,
  PRIMARY KEY (token_hash),
  KEY ix_auth_tokens_user (user_id),
  CONSTRAINT fk_auth_tokens_user FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE
) ENGINE = InnoDB;

-- The event row is the lock that serializes every inventory mutation (G1).
-- capacity is never updated by the application.
CREATE TABLE events (
  id         BIGINT       NOT NULL AUTO_INCREMENT,
  name       VARCHAR(200) NOT NULL,
  capacity   INT          NOT NULL,
  created_by BIGINT       NOT NULL,
  created_at DATETIME(6)  NOT NULL,
  PRIMARY KEY (id),
  KEY ix_events_created_by (created_by),
  CONSTRAINT fk_events_created_by FOREIGN KEY (created_by) REFERENCES users (id),
  CONSTRAINT ck_events_capacity CHECK (capacity > 0)
) ENGINE = InnoDB;

-- A hold counts against inventory only while status = 'HELD'
-- AND expires_at > database time (G2, lazy expiry). There is no
-- background job: an expired hold simply stops matching that predicate.
CREATE TABLE holds (
  id         BIGINT      NOT NULL AUTO_INCREMENT,
  event_id   BIGINT      NOT NULL,
  user_id    BIGINT      NOT NULL,
  quantity   INT         NOT NULL,
  status     VARCHAR(20) NOT NULL,
  created_at DATETIME(6) NOT NULL,
  expires_at DATETIME(6) NOT NULL,
  updated_at DATETIME(6) NULL,
  PRIMARY KEY (id),
  KEY ix_holds_event_status_expiry (event_id, status, expires_at),
  KEY ix_holds_user_created (user_id, created_at),
  CONSTRAINT fk_holds_event FOREIGN KEY (event_id) REFERENCES events (id),
  CONSTRAINT fk_holds_user FOREIGN KEY (user_id) REFERENCES users (id),
  CONSTRAINT ck_holds_quantity CHECK (quantity > 0),
  CONSTRAINT ck_holds_status CHECK (status IN ('HELD', 'CONFIRMED', 'CANCELLED'))
) ENGINE = InnoDB;

-- One booking per hold at most, enforced by uq_bookings_hold (G3, G5).
CREATE TABLE bookings (
  id           BIGINT      NOT NULL AUTO_INCREMENT,
  hold_id      BIGINT      NOT NULL,
  event_id     BIGINT      NOT NULL,
  user_id      BIGINT      NOT NULL,
  quantity     INT         NOT NULL,
  status       VARCHAR(20) NOT NULL,
  created_at   DATETIME(6) NOT NULL,
  cancelled_at DATETIME(6) NULL,
  PRIMARY KEY (id),
  CONSTRAINT uq_bookings_hold UNIQUE (hold_id),
  KEY ix_bookings_event_status (event_id, status),
  KEY ix_bookings_user_created (user_id, created_at),
  CONSTRAINT fk_bookings_hold FOREIGN KEY (hold_id) REFERENCES holds (id),
  CONSTRAINT fk_bookings_event FOREIGN KEY (event_id) REFERENCES events (id),
  CONSTRAINT fk_bookings_user FOREIGN KEY (user_id) REFERENCES users (id),
  CONSTRAINT ck_bookings_quantity CHECK (quantity > 0),
  CONSTRAINT ck_bookings_status CHECK (status IN ('CONFIRMED', 'CANCELLED'))
) ENGINE = InnoDB;

-- Stored result of a successful confirmation, keyed by (user, Idempotency-Key) (G3).
CREATE TABLE confirmations (
  id              BIGINT       NOT NULL AUTO_INCREMENT,
  user_id         BIGINT       NOT NULL,
  idempotency_key VARCHAR(100) NOT NULL,
  hold_id         BIGINT       NOT NULL,
  booking_id      BIGINT       NOT NULL,
  response_status SMALLINT     NOT NULL,
  response_body   TEXT         NOT NULL,
  created_at      DATETIME(6)  NOT NULL,
  PRIMARY KEY (id),
  CONSTRAINT uq_confirmations_user_key UNIQUE (user_id, idempotency_key),
  KEY ix_confirmations_hold (hold_id),
  CONSTRAINT fk_confirmations_user FOREIGN KEY (user_id) REFERENCES users (id),
  CONSTRAINT fk_confirmations_hold FOREIGN KEY (hold_id) REFERENCES holds (id),
  CONSTRAINT fk_confirmations_booking FOREIGN KEY (booking_id) REFERENCES bookings (id)
) ENGINE = InnoDB;
