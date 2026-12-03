package com.seatkeeper;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.JsonNode;
import com.seatkeeper.support.Api;
import com.seatkeeper.support.IntegrationTestBase;

/**
 * Events are Upcoming, Ongoing or Completed from their real start and end times, by database
 * time, with no stored status: they move between phases on their own. Only Upcoming events can be
 * booked, whatever the client sends, and tickets already booked stay available afterwards.
 */
class EventPhaseIT extends IntegrationTestBase {

    private String dbTimePlus(Duration offset) {
        LocalDateTime now = jdbc.queryForObject("SELECT UTC_TIMESTAMP(6)", LocalDateTime.class);
        return now.plus(offset).truncatedTo(ChronoUnit.SECONDS).toInstant(ZoneOffset.UTC).toString();
    }

    private long event(String organiser, String name, String startsAt, String endsAt) {
        Map<String, Object> body = new HashMap<>();
        body.put("name", name);
        body.put("capacity", 10);
        body.put("venue", "Hall");
        body.put("publish", true);
        if (startsAt != null) {
            body.put("startsAt", startsAt);
        }
        if (endsAt != null) {
            body.put("endsAt", endsAt);
        }
        Api.Resp r = api.post("/api/events", organiser, body);
        assertThat(r.status()).as(r.raw()).isEqualTo(201);
        return r.json().get("id").asLong();
    }

    private String phaseOf(String token, long eventId) {
        return api.get("/api/events/" + eventId, token).json().get("phase").asText();
    }

    private static List<Long> ids(JsonNode list) {
        List<Long> out = new ArrayList<>();
        list.get("events").forEach(e -> out.add(e.get("id").asLong()));
        return out;
    }

    private void waitUntilDbTimePasses(String instant) throws InterruptedException {
        LocalDateTime target = LocalDateTime.ofInstant(Instant.parse(instant), ZoneOffset.UTC);
        while (!jdbc.queryForObject("SELECT UTC_TIMESTAMP(6)", LocalDateTime.class).isAfter(target)) {
            Thread.sleep(200);
        }
    }

    @Test
    void phasesComeFromRealTimesAndFilterTheList() {
        String organiser = newOrganiser();
        String user = newUser("phases");
        String tag = "ph" + UUID.randomUUID().toString().substring(0, 8);
        long upcoming = event(organiser, tag + " later", dbTimePlus(Duration.ofDays(5)), dbTimePlus(Duration.ofDays(6)));
        long undated = event(organiser, tag + " undated", null, null);
        long ongoing = event(organiser, tag + " now", dbTimePlus(Duration.ofHours(-1)), dbTimePlus(Duration.ofHours(1)));
        long completed = event(organiser, tag + " done", dbTimePlus(Duration.ofHours(-3)), dbTimePlus(Duration.ofHours(-1)));
        // No end time: ongoing until the end of its start day (Asia/Kolkata), so two days ago is over.
        long oldNoEnd = event(organiser, tag + " old", dbTimePlus(Duration.ofDays(-2)), null);

        assertThat(phaseOf(user, upcoming)).isEqualTo("UPCOMING");
        assertThat(phaseOf(user, undated)).isEqualTo("UPCOMING");
        assertThat(phaseOf(user, ongoing)).isEqualTo("ONGOING");
        assertThat(phaseOf(user, completed)).isEqualTo("COMPLETED");
        assertThat(phaseOf(user, oldNoEnd)).isEqualTo("COMPLETED");

        JsonNode all = api.get("/api/events?q=" + tag, user).json();
        assertThat(all.get("total").asLong()).isEqualTo(5);
        assertThat(all.get("phaseCounts").get("UPCOMING").asLong()).isEqualTo(2);
        assertThat(all.get("phaseCounts").get("ONGOING").asLong()).isEqualTo(1);
        assertThat(all.get("phaseCounts").get("COMPLETED").asLong()).isEqualTo(2);

        assertThat(ids(api.get("/api/events?phase=UPCOMING&q=" + tag, user).json())).containsExactly(upcoming, undated);
        assertThat(ids(api.get("/api/events?phase=ONGOING&q=" + tag, user).json())).containsExactly(ongoing);
        // Most recently finished first.
        assertThat(ids(api.get("/api/events?phase=COMPLETED&q=" + tag, user).json())).containsExactly(completed, oldNoEnd);
        assertThat(api.get("/api/events?phase=PAST", user).json().get("error").asText()).isEqualTo("INVALID_PHASE");

        // The organiser's dashboard carries the same phase on every event.
        Map<Long, String> mine = new HashMap<>();
        api.get("/api/organiser/events", organiser).json().get("events")
                .forEach(r -> mine.put(r.get("event").get("id").asLong(), r.get("event").get("phase").asText()));
        assertThat(mine).containsEntry(upcoming, "UPCOMING").containsEntry(ongoing, "ONGOING")
                .containsEntry(completed, "COMPLETED");

        // Booking is for upcoming events only, enforced by the server whatever the client sends.
        assertThat(hold(user, upcoming, 1).status()).isEqualTo(201);
        Api.Resp now = hold(newUser("ongoing"), ongoing, 1);
        assertThat(now.status()).isEqualTo(409);
        assertThat(now.json().get("error").asText()).isEqualTo("BOOKING_CLOSED");
        Api.Resp over = hold(newUser("completed"), completed, 1);
        assertThat(over.status()).isEqualTo(409);
        assertThat(over.json().get("error").asText()).isEqualTo("BOOKING_CLOSED");
        assertThat(dbCount("SELECT COUNT(*) FROM holds WHERE event_id IN (?, ?)", ongoing, completed)).isZero();
    }

    @Test
    void anEventMovesThroughThePhasesOnItsOwnAndItsTicketStaysAvailable() throws Exception {
        String organiser = newOrganiser();
        String startsAt = dbTimePlus(Duration.ofSeconds(4));
        String endsAt = dbTimePlus(Duration.ofSeconds(8));
        long eventId = event(organiser, "Short session " + UUID.randomUUID(), startsAt, endsAt);
        String user = newUser("short");

        assertThat(phaseOf(user, eventId)).isEqualTo("UPCOMING");
        Api.Resp h = hold(user, eventId, 1);
        assertThat(h.status()).as(h.raw()).isEqualTo(201);
        Api.Resp c = confirm(user, h.json().get("id").asLong(), UUID.randomUUID().toString());
        assertThat(c.status()).as(c.raw()).isEqualTo(201);
        long bookingId = c.json().get("bookingId").asLong();

        waitUntilDbTimePasses(startsAt);
        assertThat(phaseOf(user, eventId)).isEqualTo("ONGOING");
        waitUntilDbTimePasses(endsAt);
        assertThat(phaseOf(user, eventId)).isEqualTo("COMPLETED");

        // Still in the attendee's bookings, now marked completed, and the ticket still downloads.
        JsonNode mine = api.get("/api/me/bookings", user).json();
        assertThat(mine.get("events").get(String.valueOf(eventId)).get("phase").asText()).isEqualTo("COMPLETED");
        boolean listed = false;
        for (JsonNode b : mine.get("bookings")) {
            listed |= b.get("id").asLong() == bookingId && "CONFIRMED".equals(b.get("status").asText());
        }
        assertThat(listed).isTrue();
        HttpResponse<byte[]> pdf = HttpClient.newHttpClient().send(
                HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/bookings/" + bookingId + "/ticket"))
                        .header("Authorization", "Bearer " + user).build(), HttpResponse.BodyHandlers.ofByteArray());
        assertThat(pdf.statusCode()).isEqualTo(200);
    }
}
