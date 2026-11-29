package com.seatkeeper;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;

import com.fasterxml.jackson.databind.JsonNode;
import com.seatkeeper.booking.HoldExpiryWorker;
import com.seatkeeper.support.Api;
import com.seatkeeper.support.IntegrationTestBase;

/**
 * G2 boundary: confirm racing the cleanup worker just before, at and just after expiresAt.
 * Whatever wins, the outcome must be consistent: a booking exists if and only if the hold is
 * CONFIRMED, an expired hold is never confirmed, and inventory reconciles.
 * Hold TTL is 3 s for this class only (production 120 s).
 */
@TestPropertySource(properties = "app.hold-ttl-seconds=3")
class DeadlineIT extends IntegrationTestBase {

    @Autowired
    HoldExpiryWorker worker;

    @Test
    void confirmVersusExpiryNearTheDeadlineIsAlwaysConsistent() throws Exception {
        String organiser = newOrganiser();
        int[] offsetsMs = {-150, -60, -20, 0, 20, 60, 150};
        int confirmed = 0;
        int expired = 0;
        for (int offset : offsetsMs) {
            long eventId = createEvent(organiser, "Deadline " + offset, 4);
            String user = newUser("deadline");
            JsonNode hold = hold(user, eventId, 2).json();
            long holdId = hold.get("id").asLong();
            // The DB server is local, so its clock is the local clock; target expiresAt + offset.
            long ttlMs = Duration.between(Instant.parse(hold.get("serverTime").asText()),
                    Instant.parse(hold.get("expiresAt").asText())).toMillis();
            Thread.sleep(Math.max(0, ttlMs + offset - 150)); // ~150 ms of request latency budget

            List<Object> results = race(2, i -> i == 0
                    ? confirm(user, holdId, "deadline-" + UUID.randomUUID())
                    : (Object) worker.sweep());
            Api.Resp confirm = (Api.Resp) results.get(0);
            worker.sweep(); // materialise whatever is left

            String holdStatus = jdbc.queryForObject("SELECT status FROM holds WHERE id = ?", String.class, holdId);
            long bookings = dbCount("SELECT COUNT(*) FROM bookings WHERE hold_id = ?", holdId);
            if (confirm.status() == 201) {
                confirmed++;
                assertThat(holdStatus).isEqualTo("CONFIRMED");
                assertThat(bookings).isEqualTo(1);
                assertThat(dbAvailable(eventId)).isEqualTo(2);
            } else {
                expired++;
                assertThat(confirm.status()).as(confirm.raw()).isEqualTo(409);
                assertThat(confirm.json().get("error").asText()).isEqualTo("HOLD_EXPIRED");
                assertThat(holdStatus).isEqualTo("EXPIRED");
                assertThat(bookings).isZero();
                assertThat(dbAvailable(eventId)).isEqualTo(4);
            }
        }
        System.out.printf("DeadlineIT outcomes: confirmed=%d expired=%d%n", confirmed, expired);
        assertThat(confirmed + expired).isEqualTo(offsetsMs.length);
    }
}
