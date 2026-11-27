package com.seatkeeper;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

import com.fasterxml.jackson.databind.JsonNode;
import com.seatkeeper.support.Api;
import com.seatkeeper.support.IntegrationTestBase;

/**
 * G2 and G3 with real waiting. The hold TTL is shortened to 10 seconds for this class only
 * (production uses 120). 10 s leaves room for a slow machine between steps that must happen
 * while a hold is still live; 3 s proved too tight in a real run. Nothing in the test touches the database to force expiry.
 */
@TestPropertySource(properties = "app.hold-ttl-seconds=" + ExpiryIT.TTL_SECONDS)
class ExpiryIT extends IntegrationTestBase {

    static final int TTL_SECONDS = 10;

    private static void sleepPastTtl() throws InterruptedException {
        Thread.sleep((TTL_SECONDS + 1) * 1000L);
    }

    @Test
    void expiredHoldReleasesSeatsWithoutAnyUserAction() throws Exception {
        String organiser = newOrganiser();
        long eventId = createEvent(organiser, "Expiry workshop", 2);
        String alice = newUser("alice");
        String bob = newUser("bob");

        Api.Resp aliceHold = hold(alice, eventId, 2);
        assertThat(aliceHold.status()).isEqualTo(201);
        long aliceHoldId = aliceHold.json().get("id").asLong();
        assertThat(apiAvailable(bob, eventId)).isZero();
        assertThat(hold(bob, eventId, 1).status()).isEqualTo(409);

        sleepPastTtl();

        // Alice does nothing. The stored row still says HELD; the expiry rule stops counting it.
        assertThat(jdbcStatus(aliceHoldId)).isEqualTo("HELD");
        assertThat(apiAvailable(bob, eventId)).isEqualTo(2);
        assertThat(dbAvailable(eventId)).isEqualTo(2);

        Api.Resp bobHold = hold(bob, eventId, 2);
        assertThat(bobHold.status()).as(bobHold.raw()).isEqualTo(201);
        assertThat(dbAvailable(eventId)).isZero();

        Api.Resp lateConfirm = confirm(alice, aliceHoldId, "late-" + UUID.randomUUID());
        assertThat(lateConfirm.status()).isEqualTo(409);
        assertThat(lateConfirm.json().get("error").asText()).isEqualTo("HOLD_EXPIRED");
        assertThat(dbCount("SELECT COUNT(*) FROM bookings WHERE hold_id = ?", aliceHoldId)).isZero();
        assertThat(dbAvailable(eventId)).isZero();

        // My Bookings reports it as expired.
        JsonNode mine = api.get("/api/me/bookings", alice).json();
        assertThat(mine.get("holds").get(0).get("id").asLong()).isEqualTo(aliceHoldId);
        assertThat(mine.get("holds").get(0).get("status").asText()).isEqualTo("EXPIRED");
    }

    @Test
    void holdResponseCarriesServerGeneratedExpiry() {
        String organiser = newOrganiser();
        long eventId = createEvent(organiser, "Expiry timestamp workshop", 5);
        String user = newUser("clock");
        JsonNode hold = hold(user, eventId, 1).json();
        java.time.Instant created = java.time.Instant.parse(hold.get("createdAt").asText());
        java.time.Instant expires = java.time.Instant.parse(hold.get("expiresAt").asText());
        assertThat(java.time.Duration.between(created, expires).getSeconds()).isEqualTo(TTL_SECONDS);
        assertThat(hold.get("serverTime").asText()).endsWith("Z");
    }

    @Test
    void retryWithSameKeyReturnsOriginalBookingAfterTtlAndAfterCancellation() throws Exception {
        String organiser = newOrganiser();
        long eventId = createEvent(organiser, "Replay workshop", 4);
        String user = newUser("replay");
        long holdId = hold(user, eventId, 2).json().get("id").asLong();
        String key = "replay-" + UUID.randomUUID();

        Api.Resp first = confirm(user, holdId, key);
        assertThat(first.status()).isEqualTo(201);
        assertThat(first.header("Idempotent-Replayed")).isEqualTo("false");

        sleepPastTtl(); // the original hold's TTL has passed
        Api.Resp afterTtl = confirm(user, holdId, key);
        assertThat(afterTtl.status()).isEqualTo(201);
        assertThat(afterTtl.raw()).isEqualTo(first.raw());
        assertThat(afterTtl.header("Idempotent-Replayed")).isEqualTo("true");

        long bookingId = first.json().get("bookingId").asLong();
        assertThat(api.post("/api/bookings/" + bookingId + "/cancel", user, null).status()).isEqualTo(200);
        Api.Resp afterCancel = confirm(user, holdId, key);
        assertThat(afterCancel.status()).isEqualTo(201);
        assertThat(afterCancel.raw()).isEqualTo(first.raw());

        assertThat(dbCount("SELECT COUNT(*) FROM bookings WHERE hold_id = ?", holdId)).isEqualTo(1);
        assertThat(dbAvailable(eventId)).isEqualTo(4);
    }

    private String jdbcStatus(long holdId) {
        return jdbc.queryForObject("SELECT status FROM holds WHERE id = ?", String.class, holdId);
    }
}
