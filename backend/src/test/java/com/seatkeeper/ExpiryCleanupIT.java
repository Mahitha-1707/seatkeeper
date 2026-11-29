package com.seatkeeper;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;

import com.seatkeeper.booking.HoldExpiryWorker;
import com.seatkeeper.support.Api;
import com.seatkeeper.support.IntegrationTestBase;

/**
 * G2 with the cleanup worker: inventory recovers at the deadline even while cleanup is delayed,
 * and the worker is safe to run concurrently with itself, with cancels and with new holds.
 * Hold TTL is 10 s for this class only (production 120 s).
 */
@TestPropertySource(properties = "app.hold-ttl-seconds=" + ExpiryCleanupIT.TTL)
class ExpiryCleanupIT extends IntegrationTestBase {

    static final int TTL = 10;

    @Autowired
    HoldExpiryWorker worker;

    private static void sleepPastTtl() throws InterruptedException {
        Thread.sleep((TTL + 1) * 1000L);
    }

    @Test
    void filledEventRecoversAtDeadlineWhileCleanupIsDelayed() throws Exception {
        String organiser = newOrganiser();
        long eventId = createEvent(organiser, "Fill then expire", 6);
        List<Long> holdIds = new ArrayList<>();
        List<String> holders = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
            String u = newUser("filler" + i);
            holders.add(u);
            holdIds.add(hold(u, eventId, 2).json().get("id").asLong());
        }
        String late = newUser("late");
        assertThat(hold(late, eventId, 1).json().get("error").asText()).isEqualTo("SOLD_OUT");

        sleepPastTtl(); // nobody cancels; the scheduled sweep is disabled in tests (cleanup delayed)

        for (long id : holdIds) {
            assertThat(status(id)).isEqualTo("HELD");
        }
        assertThat(dbAvailable(eventId)).isEqualTo(6);
        assertThat(apiAvailable(late, eventId)).isEqualTo(6);
        Api.Resp newHold = hold(late, eventId, 6);
        assertThat(newHold.status()).as(newHold.raw()).isEqualTo(201);

        // An expired hold can never be confirmed, before or after cleanup.
        Api.Resp lateConfirm = confirm(holders.get(0), holdIds.get(0), "late-" + UUID.randomUUID());
        assertThat(lateConfirm.json().get("error").asText()).isEqualTo("HOLD_EXPIRED");

        worker.sweep();
        for (long id : holdIds) {
            assertThat(status(id)).isEqualTo("EXPIRED");
        }
        // The sweep touches only holds whose deadline has passed. (It covers every event in the
        // shared test database, so on a slow run the new 10 s hold may itself be past its deadline
        // by now; then EXPIRED is the correct state.) Status and availability must agree exactly.
        long newHoldId = newHold.json().get("id").asLong();
        boolean stillActive = Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT expires_at > UTC_TIMESTAMP(6) FROM holds WHERE id = ?", Boolean.class, newHoldId));
        assertThat(status(newHoldId)).isEqualTo(stillActive ? "HELD" : "EXPIRED");
        assertThat(dbCount("SELECT COUNT(*) FROM holds WHERE event_id = ? AND status = 'HELD'"
                + " AND expires_at <= UTC_TIMESTAMP(6) - INTERVAL 1 SECOND", eventId)).isZero();
        assertThat(dbAvailable(eventId)).isEqualTo(stillActive ? 0 : 6);

        Api.Resp afterCleanup = confirm(holders.get(1), holdIds.get(1), "after-" + UUID.randomUUID());
        assertThat(afterCleanup.json().get("error").asText()).isEqualTo("HOLD_EXPIRED");
        Api.Resp cancelExpired = api.post("/api/holds/" + holdIds.get(2) + "/cancel", holders.get(2), null);
        assertThat(cancelExpired.json().get("status").asText()).isEqualTo("EXPIRED");
        assertThat(cancelExpired.json().get("seatsReleased").asInt()).isZero();
        assertThat(dbCount("SELECT COUNT(*) FROM bookings WHERE event_id = ?", eventId)).isZero();
    }

    @Test
    void concurrentSweepsCancelsAndNewHoldsNeverReleaseTwice() throws Exception {
        String organiser = newOrganiser();
        long eventId = createEvent(organiser, "Concurrent expiry", 6);
        List<Long> holdIds = new ArrayList<>();
        List<String> holders = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
            String u = newUser("exp" + i);
            holders.add(u);
            holdIds.add(hold(u, eventId, 2).json().get("id").asLong());
        }
        String newcomer = newUser("newcomer");
        String second = newUser("second");
        sleepPastTtl();

        // 6 sweeps, 3 cancels of the expired holds, and 2 competing new holds of 6 seats, all at once.
        List<Object> results = race(11, i -> {
            if (i < 6) {
                return worker.sweep();
            }
            if (i < 9) {
                return api.post("/api/holds/" + holdIds.get(i - 6) + "/cancel", holders.get(i - 6), null);
            }
            return hold(i == 9 ? newcomer : second, eventId, 6);
        });

        for (long id : holdIds) {
            assertThat(status(id)).isEqualTo("EXPIRED");
        }
        for (int i = 6; i < 9; i++) {
            Api.Resp r = (Api.Resp) results.get(i);
            assertThat(r.status()).isEqualTo(200);
            assertThat(r.json().get("seatsReleased").asInt()).isZero();
        }
        long newHoldsGranted = results.subList(9, 11).stream().filter(r -> ((Api.Resp) r).status() == 201).count();
        assertThat(newHoldsGranted).isEqualTo(1);
        assertThat(dbAvailable(eventId)).isZero();
        assertThat(dbCount("SELECT COALESCE(SUM(quantity),0) FROM holds WHERE event_id = ? AND status = 'HELD'"
                + " AND expires_at > UTC_TIMESTAMP(6)", eventId)).isEqualTo(6);
    }

    private String status(long holdId) {
        return jdbc.queryForObject("SELECT status FROM holds WHERE id = ?", String.class, holdId);
    }
}
