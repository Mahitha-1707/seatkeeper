-- V6: keep the schema compatible with the previous app version during a rollback.
-- V4 made confirmations.request_hash NOT NULL. The previous release does not write that column,
-- so after a rollback every confirmation insert would fail. Allowing NULL keeps old and new
-- versions working against the same schema. The current app always writes the fingerprint and
-- treats a NULL fingerprint (a row written by the previous release) as a match on hold_id,
-- which is exactly what that release's records mean.
ALTER TABLE confirmations MODIFY request_hash CHAR(64) NULL;
