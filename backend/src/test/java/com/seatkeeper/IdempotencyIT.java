package com.seatkeeper;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.web.servlet.context.ServletWebServerApplicationContext;
import org.springframework.context.ConfigurableApplicationContext;

import com.seatkeeper.auth.Tokens;
import com.seatkeeper.support.Api;
import com.seatkeeper.support.IntegrationTestBase;

/** G3 extras: lost response then retry, replay after an application restart, stored fingerprints. */
class IdempotencyIT extends IntegrationTestBase {

    @Test
    void lostResponseThenRetryGivesOneBooking() throws Exception {
        String organiser = newOrganiser();
        long eventId = createEvent(organiser, "Lost response", 5);
        String user = newUser("lost");
        long holdId = hold(user, eventId, 2).json().get("id").asLong();
        String key = "lost-" + UUID.randomUUID();

        // The client gives up almost immediately, so the response is lost whether or not the
        // server committed. The retry with the same key must settle it with exactly one booking.
        HttpClient impatient = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build();
        HttpRequest first = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/holds/" + holdId + "/confirm"))
                .timeout(Duration.ofMillis(1))
                .header("Authorization", "Bearer " + user)
                .header("Idempotency-Key", key)
                .POST(HttpRequest.BodyPublishers.noBody())
                .build();
        try {
            impatient.send(first, HttpResponse.BodyHandlers.ofString());
        } catch (HttpTimeoutException expected) {
            // response lost
        }
        Thread.sleep(500);

        Api.Resp retry = confirm(user, holdId, key);
        Api.Resp again = confirm(user, holdId, key);
        assertThat(retry.status()).as(retry.raw()).isEqualTo(201);
        assertThat(again.raw()).isEqualTo(retry.raw());
        assertThat(again.header("Idempotent-Replayed")).isEqualTo("true");
        assertThat(dbCount("SELECT COUNT(*) FROM bookings WHERE hold_id = ?", holdId)).isEqualTo(1);
        assertThat(dbCount("SELECT COUNT(*) FROM confirmations WHERE hold_id = ?", holdId)).isEqualTo(1);
    }

    @Test
    void replayAfterApplicationRestartReturnsTheOriginalBooking() {
        String organiser = newOrganiser();
        long eventId = createEvent(organiser, "Restart replay", 5);
        String user = newUser("restart");
        long holdId = hold(user, eventId, 3).json().get("id").asLong();
        String key = "restart-" + UUID.randomUUID();

        String original;
        try (ConfigurableApplicationContext before = startInstance()) {
            original = instanceApi(before).post("/api/holds/" + holdId + "/confirm", user, null,
                    java.util.Map.of("Idempotency-Key", key)).raw();
        }
        try (ConfigurableApplicationContext after = startInstance()) {
            Api.Resp replay = instanceApi(after).post("/api/holds/" + holdId + "/confirm", user, null,
                    java.util.Map.of("Idempotency-Key", key));
            assertThat(replay.status()).isEqualTo(201);
            assertThat(replay.raw()).isEqualTo(original);
            assertThat(replay.header("Idempotent-Replayed")).isEqualTo("true");
        }
        assertThat(dbCount("SELECT COUNT(*) FROM bookings WHERE hold_id = ?", holdId)).isEqualTo(1);
    }

    @Test
    void fingerprintsAreStoredForEveryRecordIncludingBackfilledOnes() {
        String organiser = newOrganiser();
        long eventId = createEvent(organiser, "Fingerprint", 5);
        String user = newUser("fp");
        long holdId = hold(user, eventId, 1).json().get("id").asLong();
        confirm(user, holdId, "fp-" + UUID.randomUUID());

        // The current release always writes a fingerprint (NULL only comes from the previous release, see V6).
        assertThat(dbCount("SELECT COUNT(*) FROM confirmations WHERE hold_id = ? AND request_hash IS NULL", holdId)).isZero();
        // V4's SQL backfill and the Java fingerprint agree for every stored row.
        assertThat(dbCount("SELECT COUNT(*) FROM confirmations"
                + " WHERE request_hash <> SHA2(CONCAT(operation, ':', hold_id), 256)")).isZero();
        String stored = jdbc.queryForObject("SELECT request_hash FROM confirmations WHERE hold_id = ?", String.class, holdId);
        assertThat(stored).isEqualTo(Tokens.hash("CONFIRM_HOLD:" + holdId));
    }

    private ConfigurableApplicationContext startInstance() {
        return new SpringApplicationBuilder(SeatkeeperApplication.class).profiles("test").run("--server.port=0");
    }

    private Api instanceApi(ConfigurableApplicationContext ctx) {
        return new Api("http://localhost:" + ((ServletWebServerApplicationContext) ctx).getWebServer().getPort());
    }
}
