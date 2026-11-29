-- V7: email OTP verification for new signups. Additive only; existing accounts are untouched.

-- NULL for every account created before email verification existed (see README: existing accounts).
ALTER TABLE users ADD COLUMN email_verified_at DATETIME(6) NULL AFTER role;

-- One row per code sent. Only a keyed HMAC digest of the code is stored, bound to
-- (challenge id, email, purpose). A newer challenge for the same email and purpose supersedes
-- older ones. attempts counts wrong guesses for this challenge.
CREATE TABLE email_challenges (
  id            BIGINT       NOT NULL AUTO_INCREMENT,
  purpose       VARCHAR(20)  NOT NULL,
  email         VARCHAR(254) NOT NULL,
  display_name  VARCHAR(100) NOT NULL,
  code_digest   CHAR(64)     NOT NULL,
  request_ip    VARCHAR(45)  NULL,
  created_at    DATETIME(6)  NOT NULL,
  expires_at    DATETIME(6)  NOT NULL,
  attempts      INT          NOT NULL DEFAULT 0,
  max_attempts  INT          NOT NULL,
  consumed_at   DATETIME(6)  NULL,
  superseded_at DATETIME(6)  NULL,
  PRIMARY KEY (id),
  KEY ix_challenges_email (email, purpose, created_at),
  KEY ix_challenges_ip (request_ip, created_at),
  CONSTRAINT ck_challenges_purpose CHECK (purpose IN ('SIGNUP'))
) ENGINE = InnoDB;

-- Short-lived, single-use permission to create an account for one verified email address.
CREATE TABLE enrollment_grants (
  token_hash   CHAR(64)     NOT NULL,
  challenge_id BIGINT       NOT NULL,
  email        VARCHAR(254) NOT NULL,
  display_name VARCHAR(100) NOT NULL,
  created_at   DATETIME(6)  NOT NULL,
  expires_at   DATETIME(6)  NOT NULL,
  consumed_at  DATETIME(6)  NULL,
  PRIMARY KEY (token_hash),
  CONSTRAINT uq_grants_challenge UNIQUE (challenge_id),
  CONSTRAINT fk_grants_challenge FOREIGN KEY (challenge_id) REFERENCES email_challenges (id)
) ENGINE = InnoDB;

-- Transactional outbox: emails are recorded in the same transaction as the change that causes
-- them and delivered asynchronously, so a mail outage never blocks or corrupts that change.
CREATE TABLE email_outbox (
  id              BIGINT       NOT NULL AUTO_INCREMENT,
  kind            VARCHAR(30)  NOT NULL,
  to_email        VARCHAR(254) NOT NULL,
  subject         VARCHAR(200) NOT NULL,
  body_text       TEXT         NOT NULL,
  body_html       TEXT         NOT NULL,
  challenge_id    BIGINT       NULL,
  status          VARCHAR(20)  NOT NULL,
  attempts        INT          NOT NULL DEFAULT 0,
  next_attempt_at DATETIME(6)  NOT NULL,
  locked_until    DATETIME(6)  NULL,
  last_error      VARCHAR(300) NULL,
  created_at      DATETIME(6)  NOT NULL,
  sent_at         DATETIME(6)  NULL,
  PRIMARY KEY (id),
  KEY ix_outbox_due (status, next_attempt_at),
  CONSTRAINT ck_outbox_status CHECK (status IN ('PENDING', 'SENT', 'FAILED', 'SKIPPED')),
  CONSTRAINT fk_outbox_challenge FOREIGN KEY (challenge_id) REFERENCES email_challenges (id)
) ENGINE = InnoDB;
