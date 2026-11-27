package com.seatkeeper;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.web.servlet.context.ServletWebServerApplicationContext;

import com.seatkeeper.support.Api;
import com.seatkeeper.support.IntegrationTestBase;

/** G1, G3, G5 under real concurrency against real MySQL. Default 120-second hold TTL. */
class ConcurrencyIT extends IntegrationTestBase {

    @Test
    void twoUsersRaceForTheLastSeat_exactlyOneHoldSucceeds() {
        String organiser = newOrganiser();
        for (int round = 0; round < 15; round++) {
            long eventId = createEvent(organiser, "Last seat round " + round, 1);
            String alice = newUser("alice");
            String bob = newUser("bob");
            String[] tokens = {alice, bob};

            List<Api.Resp> results = race(2, i -> hold(tokens[i], eventId, 1));

            long created = results.stream().filter(r -> r.status() == 201).count();
            long soldOut = results.stream()
                    .filter(r -> r.status() == 409 && "SOLD_OUT".equals(r.json().get("error").asText())).count();
            assertThat(created).as("round %d: %s", round, results).isEqualTo(1);
            assertThat(soldOut).isEqualTo(1);
            assertThat(dbAvailable(eventId)).isZero();
            assertThat(apiAvailable(alice, eventId)).isZero();
            assertThat(dbCount("SELECT COUNT(*) FROM holds WHERE event_id = ?", eventId)).isEqualTo(1);
        }
    }

    @Test
    void concurrentMixedQuantitiesAcrossTwoBackendInstances_neverExceedCapacity() {
        // A second, independent application instance (own Tomcat, own connection pool)
        // on the same MySQL database. Requests alternate between the two instances.
        try (var second = new SpringApplicationBuilder(SeatkeeperApplication.class)
                // Command-line args outrank application.properties (server.port=${PORT:8080}).
                .profiles("test").run("--server.port=0")) {
            int secondPort = ((ServletWebServerApplicationContext) second).getWebServer().getPort();
            Api[] instances = {api, new Api("http://localhost:" + secondPort)};

            int capacity = 50;
            int requests = 40;
            String organiser = newOrganiser();
            long eventId = createEvent(organiser, "Mixed quantity workshop", capacity);
            List<String> users = new ArrayList<>();
            for (int i = 0; i < requests; i++) {
                users.add(newUser("buyer" + i));
            }
            int[] quantity = new int[requests];
            for (int i = 0; i < requests; i++) {
                quantity[i] = 1 + (i * 7) % 5; // 1..5
            }

            List<Api.Resp> holds = race(requests, i -> instances[i % 2].post(
                    "/api/events/" + eventId + "/holds", users.get(i), Map.of("quantity", quantity[i])));

            int accepted = 0;
            List<Integer> rejectedQuantities = new ArrayList<>();
            List<long[]> acceptedHolds = new ArrayList<>(); // {userIndex, holdId}
            for (int i = 0; i < requests; i++) {
                Api.Resp r = holds.get(i);
                if (r.status() == 201) {
                    accepted += quantity[i];
                    acceptedHolds.add(new long[]{i, r.json().get("id").asLong()});
                } else {
                    assertThat(r.status()).as(r.raw()).isEqualTo(409);
                    rejectedQuantities.add(quantity[i]);
                }
            }
            long available = dbAvailable(eventId);
            assertThat(accepted).isLessThanOrEqualTo(capacity);
            assertThat(available).isEqualTo(capacity - accepted);
            assertThat(apiAvailable(users.get(0), eventId)).isEqualTo(available);
            // Availability only decreased during the race, so every rejected request must have
            // asked for more than what is left now. This proves seats were not under-allocated.
            assertThat(rejectedQuantities).allMatch(q -> q > available);
            assertThat(dbCount("SELECT COALESCE(SUM(quantity),0) FROM holds WHERE event_id = ? AND status = 'HELD'",
                    eventId)).isEqualTo(accepted);

            // Confirm every accepted hold concurrently, again spread over both instances.
            List<Api.Resp> confirms = race(acceptedHolds.size(), i -> {
                long[] h = acceptedHolds.get(i);
                return instances[i % 2].post("/api/holds/" + h[1] + "/confirm", users.get((int) h[0]), null,
                        Map.of("Idempotency-Key", UUID.randomUUID().toString()));
            });
            assertThat(confirms).allMatch(r -> r.status() == 201);
            assertThat(dbCount("SELECT COALESCE(SUM(quantity),0) FROM bookings WHERE event_id = ? AND status = 'CONFIRMED'",
                    eventId)).isEqualTo(accepted).isLessThanOrEqualTo(capacity);
            assertThat(dbAvailable(eventId)).isEqualTo(capacity - accepted);
            assertThat(apiAvailable(users.get(0), eventId)).isEqualTo(capacity - accepted);
        }
    }

    @Test
    void sameKeyConfirmedConcurrently_returnsOneBookingToEveryCaller() {
        String organiser = newOrganiser();
        long eventId = createEvent(organiser, "Idempotency workshop", 10);
        String user = newUser("idem");
        long holdId = hold(user, eventId, 3).json().get("id").asLong();
        String key = "confirm-" + UUID.randomUUID();

        List<Api.Resp> results = race(12, i -> confirm(user, holdId, key));

        assertThat(results).allMatch(r -> r.status() == 201);
        assertThat(results.stream().map(Api.Resp::raw).distinct()).hasSize(1);
        assertThat(results.stream().filter(r -> "false".equals(r.header("Idempotent-Replayed")))).hasSize(1);
        assertThat(dbCount("SELECT COUNT(*) FROM bookings WHERE hold_id = ?", holdId)).isEqualTo(1);
        assertThat(dbCount("SELECT COUNT(*) FROM confirmations WHERE hold_id = ?", holdId)).isEqualTo(1);
        assertThat(dbAvailable(eventId)).isEqualTo(7);

        // The same key for a different hold is rejected and creates nothing.
        long otherHold = hold(user, eventId, 1).json().get("id").asLong();
        Api.Resp reused = confirm(user, otherHold, key);
        assertThat(reused.status()).isEqualTo(422);
        assertThat(reused.json().get("error").asText()).isEqualTo("IDEMPOTENCY_KEY_REUSED");
        assertThat(dbCount("SELECT COUNT(*) FROM bookings WHERE hold_id = ?", otherHold)).isZero();
    }

    @Test
    void differentKeysConfirmedConcurrently_createAtMostOneBooking() {
        String organiser = newOrganiser();
        long eventId = createEvent(organiser, "Different keys workshop", 10);
        String user = newUser("keys");
        long holdId = hold(user, eventId, 4).json().get("id").asLong();

        List<Api.Resp> results = race(10, i -> confirm(user, holdId, "key-" + i + "-" + UUID.randomUUID()));

        assertThat(results.stream().filter(r -> r.status() == 201)).hasSize(1);
        assertThat(results.stream().filter(r -> r.status() == 409
                && "HOLD_ALREADY_CONFIRMED".equals(r.json().get("error").asText()))).hasSize(9);
        assertThat(dbCount("SELECT COUNT(*) FROM bookings WHERE hold_id = ?", holdId)).isEqualTo(1);
        assertThat(dbAvailable(eventId)).isEqualTo(6);
        assertThat(apiAvailable(user, eventId)).isEqualTo(6);
    }

    @Test
    void confirmRacingCancel_exactlyOneWinsAndInventoryReconciles() {
        String organiser = newOrganiser();
        for (int round = 0; round < 15; round++) {
            long eventId = createEvent(organiser, "Confirm vs cancel " + round, 3);
            String user = newUser("racer");
            long holdId = hold(user, eventId, 2).json().get("id").asLong();

            List<Api.Resp> results = race(2, i -> i == 0
                    ? confirm(user, holdId, "race-" + UUID.randomUUID())
                    : api.post("/api/holds/" + holdId + "/cancel", user, null));
            Api.Resp confirm = results.get(0);
            Api.Resp cancel = results.get(1);

            long bookings = dbCount("SELECT COUNT(*) FROM bookings WHERE hold_id = ?", holdId);
            assertThat(bookings).isLessThanOrEqualTo(1);
            if (confirm.status() == 201) {
                assertThat(cancel.status()).as(cancel.raw()).isEqualTo(409);
                assertThat(bookings).isEqualTo(1);
                assertThat(dbAvailable(eventId)).isEqualTo(1);
            } else {
                assertThat(confirm.status()).as(confirm.raw()).isEqualTo(409);
                assertThat(confirm.json().get("error").asText()).isEqualTo("HOLD_CANCELLED");
                assertThat(cancel.status()).isEqualTo(200);
                assertThat(cancel.json().get("seatsReleased").asInt()).isEqualTo(2);
                assertThat(bookings).isZero();
                assertThat(dbAvailable(eventId)).isEqualTo(3);
            }
            assertThat(apiAvailable(user, eventId)).isEqualTo(dbAvailable(eventId));
        }
    }

    @Test
    void repeatedCancellations_releaseSeatsExactlyOnce() {
        String organiser = newOrganiser();
        long eventId = createEvent(organiser, "Cancellation workshop", 5);
        String user = newUser("cancel");

        long holdId = hold(user, eventId, 3).json().get("id").asLong();
        assertThat(dbAvailable(eventId)).isEqualTo(2);
        List<Api.Resp> holdCancels = race(6, i -> api.post("/api/holds/" + holdId + "/cancel", user, null));
        assertThat(holdCancels).allMatch(r -> r.status() == 200);
        assertThat(holdCancels.stream().mapToInt(r -> r.json().get("seatsReleased").asInt()).sum()).isEqualTo(3);
        assertThat(dbAvailable(eventId)).isEqualTo(5);

        long holdId2 = hold(user, eventId, 2).json().get("id").asLong();
        long bookingId = confirm(user, holdId2, "book-" + UUID.randomUUID()).json().get("bookingId").asLong();
        assertThat(dbAvailable(eventId)).isEqualTo(3);
        List<Api.Resp> bookingCancels = race(6, i -> api.post("/api/bookings/" + bookingId + "/cancel", user, null));
        assertThat(bookingCancels).allMatch(r -> r.status() == 200);
        assertThat(bookingCancels.stream().mapToInt(r -> r.json().get("seatsReleased").asInt()).sum()).isEqualTo(2);
        assertThat(dbAvailable(eventId)).isEqualTo(5);

        // Sequential repeats are no-ops too.
        assertThat(api.post("/api/holds/" + holdId + "/cancel", user, null).json().get("seatsReleased").asInt()).isZero();
        assertThat(api.post("/api/bookings/" + bookingId + "/cancel", user, null).json().get("seatsReleased").asInt()).isZero();
        assertThat(dbAvailable(eventId)).isEqualTo(5);
        assertThat(apiAvailable(user, eventId)).isEqualTo(5);

        // A confirmed hold cannot be cancelled as a hold.
        long holdId3 = hold(user, eventId, 1).json().get("id").asLong();
        confirm(user, holdId3, "book-" + UUID.randomUUID());
        assertThat(api.post("/api/holds/" + holdId3 + "/cancel", user, null).status()).isEqualTo(409);
        assertThat(dbAvailable(eventId)).isEqualTo(4);
    }
}
