package com.seatkeeper;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

import org.junit.jupiter.api.Test;

import com.seatkeeper.support.Api;
import com.seatkeeper.support.IntegrationTestBase;

/**
 * Mandatory acceptance test 1 (G1/G5) on real MySQL: 100 simultaneous one-seat holds against
 * 10 seats, and mixed quantities with concurrent cancellations, confirmations and new holds.
 * A sampler thread checks held + confirmed <= capacity in MySQL throughout each run.
 */
class LoadIT extends IntegrationTestBase {

    /** Repeatedly measures active held + confirmed seats in MySQL and records the maximum. */
    private final class InvariantSampler implements AutoCloseable {
        final AtomicLong maxUsed = new AtomicLong();
        final AtomicLong samples = new AtomicLong();
        final AtomicBoolean running = new AtomicBoolean(true);
        final Thread thread;

        InvariantSampler(long eventId) {
            thread = new Thread(() -> {
                while (running.get()) {
                    Long used = jdbc.queryForObject("""
                            SELECT COALESCE((SELECT SUM(quantity) FROM holds WHERE event_id = ? AND status = 'HELD'
                                             AND expires_at > UTC_TIMESTAMP(6)), 0)
                                 + COALESCE((SELECT SUM(quantity) FROM bookings WHERE event_id = ?
                                             AND status = 'CONFIRMED'), 0)
                            """, Long.class, eventId, eventId);
                    maxUsed.accumulateAndGet(used, Math::max);
                    samples.incrementAndGet();
                }
            });
            thread.start();
        }

        @Override
        public void close() throws InterruptedException {
            running.set(false);
            thread.join();
        }
    }

    private List<String> users(int n, String prefix) {
        List<String> tokens = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            tokens.add(newUser(prefix + i));
        }
        return tokens;
    }

    @Test
    void hundredSimultaneousOneSeatHoldsAgainstTenSeats() throws Exception {
        String organiser = newOrganiser();
        long eventId = createEvent(organiser, "100 vs 10", 10);
        List<String> users = users(100, "rush");

        List<Api.Resp> results;
        try (InvariantSampler sampler = new InvariantSampler(eventId)) {
            results = race(100, i -> hold(users.get(i), eventId, 1));
            sampler.close();
            System.out.printf("LoadIT 100v10: samples=%d maxUsed=%d%n", sampler.samples.get(), sampler.maxUsed.get());
            assertThat(sampler.maxUsed.get()).isLessThanOrEqualTo(10);
        }

        long granted = results.stream().filter(r -> r.status() == 201).count();
        long soldOut = results.stream().filter(r -> r.status() == 409
                && "SOLD_OUT".equals(r.json().get("error").asText())).count();
        assertThat(granted).isEqualTo(10);
        assertThat(soldOut).isEqualTo(90);
        assertThat(dbCount("SELECT COUNT(*) FROM holds WHERE event_id = ?", eventId)).isEqualTo(10);
        assertThat(dbCount("SELECT COALESCE(SUM(quantity),0) FROM holds WHERE event_id = ? AND status = 'HELD'",
                eventId)).isEqualTo(10);
        assertThat(dbAvailable(eventId)).isZero();
        assertThat(apiAvailable(users.get(0), eventId)).isZero();
    }

    @Test
    void mixedQuantitiesWithConcurrentCancelsConfirmsAndNewHolds() throws Exception {
        int capacity = 30;
        String organiser = newOrganiser();
        long eventId = createEvent(organiser, "Mixed load", capacity);
        List<String> first = users(40, "wave1-");
        List<String> second = users(30, "wave2-");

        try (InvariantSampler sampler = new InvariantSampler(eventId)) {
            // Wave 1: 40 users, 1 to 4 seats each, all at once.
            List<Api.Resp> wave1 = race(40, i -> hold(first.get(i), eventId, 1 + i % 4));
            List<long[]> granted = new ArrayList<>(); // {userIndex, holdId, quantity}
            for (int i = 0; i < 40; i++) {
                if (wave1.get(i).status() == 201) {
                    granted.add(new long[]{i, wave1.get(i).json().get("id").asLong(), 1 + i % 4});
                } else {
                    assertThat(wave1.get(i).status()).isEqualTo(409);
                }
            }
            assertThat(granted.stream().mapToLong(g -> g[2]).sum()).isLessThanOrEqualTo(capacity);

            // Wave 2, all at once: cancel even-indexed grants (each twice, to prove release-once),
            // confirm odd-indexed grants, and 30 new users try to hold 1 to 3 seats.
            List<long[]> toCancel = new ArrayList<>();
            List<long[]> toConfirm = new ArrayList<>();
            for (int k = 0; k < granted.size(); k++) {
                (k % 2 == 0 ? toCancel : toConfirm).add(granted.get(k));
            }
            int n = toCancel.size() * 2 + toConfirm.size() + second.size();
            List<Api.Resp> wave2 = race(n, i -> {
                if (i < toCancel.size() * 2) {
                    long[] g = toCancel.get(i / 2);
                    return api.post("/api/holds/" + g[1] + "/cancel", first.get((int) g[0]), null);
                }
                int j = i - toCancel.size() * 2;
                if (j < toConfirm.size()) {
                    long[] g = toConfirm.get(j);
                    return api.post("/api/holds/" + g[1] + "/confirm", first.get((int) g[0]), null,
                            Map.of("Idempotency-Key", "load-" + UUID.randomUUID()));
                }
                int u = j - toConfirm.size();
                return hold(second.get(u), eventId, 1 + u % 3);
            });

            sampler.close();
            System.out.printf("LoadIT mixed: grantedWave1=%d samples=%d maxUsed=%d%n",
                    granted.size(), sampler.samples.get(), sampler.maxUsed.get());
            assertThat(sampler.maxUsed.get()).isLessThanOrEqualTo(capacity);

            // Each cancelled hold released its exact quantity exactly once across the two attempts.
            long expectedReleased = toCancel.stream().mapToLong(g -> g[2]).sum();
            long released = wave2.subList(0, toCancel.size() * 2).stream()
                    .mapToLong(r -> r.json().get("seatsReleased").asLong()).sum();
            assertThat(released).isEqualTo(expectedReleased);
            // Every confirmation succeeded and produced exactly one booking.
            assertThat(wave2.subList(toCancel.size() * 2, toCancel.size() * 2 + toConfirm.size()))
                    .allMatch(r -> r.status() == 201);
            for (long[] g : toConfirm) {
                assertThat(dbCount("SELECT COUNT(*) FROM bookings WHERE hold_id = ?", g[1])).isEqualTo(1);
            }
        }

        // The books reconcile exactly (G5), in MySQL and through the API.
        long held = dbCount("SELECT COALESCE(SUM(quantity),0) FROM holds WHERE event_id = ? AND status = 'HELD'"
                + " AND expires_at > UTC_TIMESTAMP(6)", eventId);
        long booked = dbCount("SELECT COALESCE(SUM(quantity),0) FROM bookings WHERE event_id = ? AND status = 'CONFIRMED'",
                eventId);
        assertThat(held + booked).isLessThanOrEqualTo(capacity);
        assertThat(dbAvailable(eventId)).isEqualTo(capacity - held - booked);
        assertThat(apiAvailable(first.get(0), eventId)).isEqualTo(capacity - held - booked);
        assertThat(dbCount("SELECT COUNT(*) FROM holds h WHERE h.event_id = ? AND h.status = 'CONFIRMED'"
                + " AND NOT EXISTS (SELECT 1 FROM bookings b WHERE b.hold_id = h.id)", eventId)).isZero();
    }
}
