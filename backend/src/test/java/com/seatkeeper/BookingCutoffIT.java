package com.seatkeeper;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.seatkeeper.support.Api;
import com.seatkeeper.support.IntegrationTestBase;

/**
 * Booking closes when an event starts. New holds are refused from the start time on, a hold made
 * just before the start expires at the start (so its countdown is honest), a confirmation after the
 * start is refused, and an idempotent replay of a confirmation made in time still returns the
 * booking. Events without a date stay open.
 */
class BookingCutoffIT extends IntegrationTestBase {

    /** Database time plus an offset, as the ISO instant the API accepts. */
    private String dbTimePlus(Duration offset) {
        LocalDateTime now = jdbc.queryForObject("SELECT UTC_TIMESTAMP(6)", LocalDateTime.class);
        return now.plus(offset).truncatedTo(ChronoUnit.SECONDS).toInstant(ZoneOffset.UTC).toString();
    }

    private long eventStarting(String organiser, String startsAt) {
        Api.Resp r = api.post("/api/events", organiser,
                Map.of("name", "Cut-off " + UUID.randomUUID(), "capacity", 10, "startsAt", startsAt,
                        "venue", "Hall", "publish", true));
        assertThat(r.status()).as(r.raw()).isEqualTo(201);
        return r.json().get("id").asLong();
    }

    private void waitUntilDbTimePasses(String instant) throws InterruptedException {
        LocalDateTime target = LocalDateTime.ofInstant(Instant.parse(instant), ZoneOffset.UTC);
        while (!jdbc.queryForObject("SELECT UTC_TIMESTAMP(6)", LocalDateTime.class).isAfter(target)) {
            Thread.sleep(200);
        }
    }

    @Test
    void startedEventRefusesNewHolds() {
        String organiser = newOrganiser();
        long eventId = eventStarting(organiser, dbTimePlus(Duration.ofMinutes(-5)));
        String user = newUser("late");

        Api.Resp h = hold(user, eventId, 1);
        assertThat(h.status()).isEqualTo(409);
        assertThat(h.json().get("error").asText()).isEqualTo("BOOKING_CLOSED");
        assertThat(dbCount("SELECT COUNT(*) FROM holds WHERE event_id = ?", eventId)).isZero();
        assertThat(dbAvailable(eventId)).isEqualTo(10);
    }

    @Test
    void holdJustBeforeTheStartEndsAtTheStart() {
        String organiser = newOrganiser();
        String startsAt = dbTimePlus(Duration.ofSeconds(40));
        long eventId = eventStarting(organiser, startsAt);

        Api.Resp h = hold(newUser("early"), eventId, 2);
        assertThat(h.status()).as(h.raw()).isEqualTo(201);
        assertThat(Instant.parse(h.json().get("expiresAt").asText())).isEqualTo(Instant.parse(startsAt));

        // An event far in the future keeps the normal 2-minute hold.
        long later = eventStarting(organiser, dbTimePlus(Duration.ofDays(3)));
        Api.Resp normal = hold(newUser("normal"), later, 1);
        assertThat(normal.status()).as(normal.raw()).isEqualTo(201);
        long ttl = Duration.between(Instant.parse(normal.json().get("serverTime").asText()),
                Instant.parse(normal.json().get("expiresAt").asText())).toSeconds();
        assertThat(ttl).isEqualTo(120);
    }

    @Test
    void confirmAfterTheStartIsRefusedButAnEarlierConfirmReplays() throws Exception {
        String organiser = newOrganiser();
        String startsAt = dbTimePlus(Duration.ofSeconds(4));
        long eventId = eventStarting(organiser, startsAt);

        // Confirmed in time, replayed after the start: the same booking comes back.
        String onTime = newUser("ontime");
        Api.Resp held = hold(onTime, eventId, 1);
        assertThat(held.status()).as(held.raw()).isEqualTo(201);
        String key = UUID.randomUUID().toString();
        Api.Resp first = confirm(onTime, held.json().get("id").asLong(), key);
        assertThat(first.status()).as(first.raw()).isEqualTo(201);

        // A hold left open across the start. Its expiry is pushed past the start by hand, as a hold
        // from the previous release could be, to show the confirm check itself refuses it.
        String late = newUser("acrossstart");
        Api.Resp open = hold(late, eventId, 1);
        assertThat(open.status()).as(open.raw()).isEqualTo(201);
        long openId = open.json().get("id").asLong();
        jdbc.update("UPDATE holds SET expires_at = UTC_TIMESTAMP(6) + INTERVAL 60 SECOND WHERE id = ?", openId);

        waitUntilDbTimePasses(startsAt);

        Api.Resp replay = confirm(onTime, held.json().get("id").asLong(), key);
        assertThat(replay.status()).isEqualTo(201);
        assertThat(replay.header("Idempotent-Replayed")).isEqualTo("true");
        assertThat(replay.json().get("bookingId").asLong()).isEqualTo(first.json().get("bookingId").asLong());

        Api.Resp refused = confirm(late, openId, UUID.randomUUID().toString());
        assertThat(refused.status()).isEqualTo(409);
        assertThat(refused.json().get("error").asText()).isEqualTo("BOOKING_CLOSED");
        assertThat(dbCount("SELECT COUNT(*) FROM bookings WHERE hold_id = ?", openId)).isZero();
        assertThat(dbCount("SELECT COUNT(*) FROM bookings WHERE event_id = ? AND status = 'CONFIRMED'", eventId))
                .isEqualTo(1);

        assertThat(hold(newUser("after"), eventId, 1).json().get("error").asText()).isEqualTo("BOOKING_CLOSED");
    }

    @Test
    void undatedEventsStayOpen() {
        long eventId = createEvent(newOrganiser(), "No date yet", 3);
        assertThat(hold(newUser("undated"), eventId, 1).status()).isEqualTo(201);
    }
}
