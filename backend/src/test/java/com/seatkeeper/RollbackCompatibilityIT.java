package com.seatkeeper;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.seatkeeper.support.Api;
import com.seatkeeper.support.IntegrationTestBase;

/**
 * The schema after V3..V6 must keep working for the previous release, so production can be
 * rolled back without a database restore. These tests replay the previous release's exact SQL.
 */
class RollbackCompatibilityIT extends IntegrationTestBase {

    @Test
    void previousReleaseConfirmationInsertStillWorksAndReplaysInTheNewRelease() {
        String organiser = newOrganiser();
        long eventId = createEvent(organiser, "Rollback compat", 5);
        String user = newUser("legacy");
        long userId = userId(user);
        long holdId = hold(user, eventId, 2).json().get("id").asLong();
        String key = "legacy-" + UUID.randomUUID();

        // What the previous release does on confirm, statement for statement (no operation, no request_hash).
        jdbc.update("UPDATE holds SET status = 'CONFIRMED', updated_at = UTC_TIMESTAMP(6) WHERE id = ? AND status = 'HELD'", holdId);
        jdbc.update("INSERT INTO bookings (hold_id, event_id, user_id, quantity, status, created_at)"
                + " VALUES (?, ?, ?, 2, 'CONFIRMED', UTC_TIMESTAMP(6))", holdId, eventId, userId);
        long bookingId = jdbc.queryForObject("SELECT id FROM bookings WHERE hold_id = ?", Long.class, holdId);
        String legacyBody = "{\"bookingId\":" + bookingId + ",\"holdId\":" + holdId + ",\"status\":\"CONFIRMED\"}";
        jdbc.update("INSERT INTO confirmations (user_id, idempotency_key, hold_id, booking_id, response_status, response_body, created_at)"
                + " VALUES (?, ?, ?, ?, 201, ?, UTC_TIMESTAMP(6))", userId, key, holdId, bookingId, legacyBody);

        // The new release replays the legacy record for the same hold...
        Api.Resp replay = confirm(user, holdId, key);
        assertThat(replay.status()).isEqualTo(201);
        assertThat(replay.raw()).isEqualTo(legacyBody);
        assertThat(replay.header("Idempotent-Replayed")).isEqualTo("true");
        // ...and still rejects that key for a different hold.
        long otherHold = hold(user, eventId, 1).json().get("id").asLong();
        assertThat(confirm(user, otherHold, key).status()).isEqualTo(422);
        assertThat(dbCount("SELECT COUNT(*) FROM bookings WHERE hold_id = ?", holdId)).isEqualTo(1);
    }

    @Test
    void previousReleaseEventInsertCreatesAVisibleEvent() {
        String organiser = newOrganiser();
        long organiserId = userId(organiser);
        // The previous release inserts events without status; V5's column default keeps them visible.
        jdbc.update("INSERT INTO events (name, capacity, created_by, created_at) VALUES ('Legacy event', 3, ?, UTC_TIMESTAMP(6))",
                organiserId);
        long id = jdbc.queryForObject("SELECT MAX(id) FROM events WHERE created_by = ?", Long.class, organiserId);
        assertThat(jdbc.queryForObject("SELECT status FROM events WHERE id = ?", String.class, id)).isEqualTo("PUBLISHED");
        assertThat(api.get("/api/events/" + id, newUser("viewer")).status()).isEqualTo(200);
    }
}
