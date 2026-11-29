package com.seatkeeper.support;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.IntFunction;

import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

/**
 * Starts the real application on a random port against real MySQL and talks to it over HTTP.
 * Every test creates its own users and events, so tests never depend on each other's data.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
public abstract class IntegrationTestBase {

    @LocalServerPort
    protected int port;

    @Autowired
    protected JdbcTemplate jdbc;

    protected Api api;

    @BeforeEach
    void setUpApi() {
        String db = jdbc.queryForObject("SELECT DATABASE()", String.class);
        assertThat(db).as("integration tests must run against a *test* database").contains("test");
        api = new Api("http://localhost:" + port);
    }

    protected String uniqueEmail(String prefix) {
        return prefix + "-" + UUID.randomUUID().toString().substring(0, 12) + "@example.test";
    }

    /** Signs up a new regular user and returns its bearer token. */
    protected String newUser(String prefix) {
        Api.Resp r = api.post("/api/auth/signup", null,
                Map.of("email", uniqueEmail(prefix), "password", "correct-horse-1", "displayName", prefix));
        assertThat(r.status()).as(r.raw()).isEqualTo(201);
        return r.json().get("token").asText();
    }

    protected long userId(String token) {
        return api.get("/api/auth/me", token).json().get("id").asLong();
    }

    /** Organisers are provisioned on the server side, exactly as the README documents. */
    protected String newOrganiser() {
        String email = uniqueEmail("organiser");
        Api.Resp r = api.post("/api/auth/signup", null,
                Map.of("email", email, "password", "correct-horse-1"));
        assertThat(r.status()).isEqualTo(201);
        jdbc.update("UPDATE users SET role = 'ORGANISER' WHERE email = ?", email);
        return r.json().get("token").asText();
    }

    /** Creates a DRAFT event and publishes it, the same two steps an organiser takes. */
    protected long createEvent(String organiserToken, String name, int capacity) {
        long id = createDraft(organiserToken, name, capacity);
        Api.Resp p = api.post("/api/events/" + id + "/publish", organiserToken, null);
        assertThat(p.status()).as(p.raw()).isEqualTo(200);
        return id;
    }

    protected long createDraft(String organiserToken, String name, int capacity) {
        Api.Resp r = api.post("/api/events", organiserToken, Map.of("name", name, "capacity", capacity));
        assertThat(r.status()).as(r.raw()).isEqualTo(201);
        assertThat(r.json().get("status").asText()).isEqualTo("DRAFT");
        return r.json().get("id").asLong();
    }

    protected Api.Resp hold(String token, long eventId, int quantity) {
        return api.post("/api/events/" + eventId + "/holds", token, Map.of("quantity", quantity));
    }

    protected Api.Resp confirm(String token, long holdId, String key) {
        return api.post("/api/holds/" + holdId + "/confirm", token, null, Map.of("Idempotency-Key", key));
    }

    protected long apiAvailable(String token, long eventId) {
        return api.get("/api/events/" + eventId, token).json().get("available").asLong();
    }

    /** Independent recomputation straight from the tables. */
    protected long dbAvailable(long eventId) {
        return jdbc.queryForObject("""
                SELECT e.capacity
                  - COALESCE((SELECT SUM(quantity) FROM holds WHERE event_id = e.id AND status = 'HELD'
                              AND expires_at > UTC_TIMESTAMP(6)), 0)
                  - COALESCE((SELECT SUM(quantity) FROM bookings WHERE event_id = e.id AND status = 'CONFIRMED'), 0)
                FROM events e WHERE e.id = ?
                """, Long.class, eventId);
    }

    protected long dbCount(String sql, Object... args) {
        return jdbc.queryForObject(sql, Long.class, args);
    }

    /** Runs n tasks that all start at the same instant and returns their results in task order. */
    protected <T> List<T> race(int n, IntFunction<T> task) {
        ExecutorService pool = Executors.newFixedThreadPool(n);
        CountDownLatch ready = new CountDownLatch(n);
        CountDownLatch go = new CountDownLatch(1);
        try {
            List<Future<T>> futures = new ArrayList<>();
            for (int i = 0; i < n; i++) {
                final int index = i;
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    go.await();
                    return task.apply(index);
                }));
            }
            ready.await(30, TimeUnit.SECONDS);
            go.countDown();
            List<T> results = new ArrayList<>();
            for (Future<T> f : futures) {
                results.add(f.get(120, TimeUnit.SECONDS));
            }
            return results;
        } catch (Exception e) {
            throw new RuntimeException(e);
        } finally {
            pool.shutdownNow();
        }
    }
}
