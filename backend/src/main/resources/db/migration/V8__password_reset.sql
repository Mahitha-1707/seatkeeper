-- V8: password reset by emailed code. Additive; the previous release never writes these rows.

-- Reset codes reuse email_challenges (same hashing, limits and outbox) with their own purpose.
ALTER TABLE email_challenges DROP CHECK ck_challenges_purpose;
ALTER TABLE email_challenges ADD CONSTRAINT ck_challenges_purpose CHECK (purpose IN ('SIGNUP', 'PASSWORD_RESET'));

-- Short-lived, single-use permission to set a new password for one account after its code was verified.
CREATE TABLE password_reset_grants (
  token_hash   CHAR(64)    NOT NULL,
  challenge_id BIGINT      NOT NULL,
  user_id      BIGINT      NOT NULL,
  created_at   DATETIME(6) NOT NULL,
  expires_at   DATETIME(6) NOT NULL,
  consumed_at  DATETIME(6) NULL,
  PRIMARY KEY (token_hash),
  CONSTRAINT uq_reset_grants_challenge UNIQUE (challenge_id),
  KEY ix_reset_grants_user (user_id),
  CONSTRAINT fk_reset_grants_challenge FOREIGN KEY (challenge_id) REFERENCES email_challenges (id),
  CONSTRAINT fk_reset_grants_user FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE
) ENGINE = InnoDB;
