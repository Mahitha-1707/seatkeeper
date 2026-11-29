package com.seatkeeper;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.JsonNode;
import com.seatkeeper.support.Api;
import com.seatkeeper.support.IntegrationTestBase;

/** V2 event details and the organiser dashboard endpoint. */
class EventDetailsIT extends IntegrationTestBase {

    @Test
    void organiserCreatesEventWithDetailsAndSeesOwnBreakdown() {
        String organiser = newOrganiser();
        Map<String, Object> body = new HashMap<>();
        body.put("name", "Spring Security workshop");
        body.put("capacity", 12);
        body.put("startsAt", "2026-12-10T09:30:00Z");
        body.put("venue", "Room 4, Tech Park");
        body.put("online", false);
        body.put("description", "Bring a laptop.");
        Api.Resp created = api.post("/api/events", organiser, body);
        assertThat(created.status()).as(created.raw()).isEqualTo(201);
        JsonNode event = created.json();
        long eventId = event.get("id").asLong();
        assertThat(event.get("startsAt").asText()).isEqualTo("2026-12-10T09:30:00Z");
        assertThat(event.get("venue").asText()).isEqualTo("Room 4, Tech Park");
        assertThat(event.get("online").asBoolean()).isFalse();
        assertThat(event.get("description").asText()).isEqualTo("Bring a laptop.");

        // Real breakdown: 3 held, 2 booked.
        String user = newUser("attendee");
        hold(user, eventId, 3);
        long toConfirm = hold(user, eventId, 2).json().get("id").asLong();
        confirm(user, toConfirm, "breakdown-" + eventId);

        JsonNode mine = api.get("/api/organiser/events", organiser).json().get("events");
        assertThat(mine).hasSize(1);
        assertThat(mine.get(0).get("event").get("id").asLong()).isEqualTo(eventId);
        assertThat(mine.get(0).get("held").asLong()).isEqualTo(3);
        assertThat(mine.get(0).get("booked").asLong()).isEqualTo(2);
        assertThat(mine.get(0).get("event").get("available").asLong()).isEqualTo(7).isEqualTo(dbAvailable(eventId));

        // Another organiser does not see it; a regular user is refused.
        String otherOrganiser = newOrganiser();
        assertThat(api.get("/api/organiser/events", otherOrganiser).json().get("events")).isEmpty();
        assertThat(api.get("/api/organiser/events", user).status()).isEqualTo(403);
        assertThat(api.get("/api/organiser/events", null).status()).isEqualTo(401);
    }

    @Test
    void detailsAreOptionalAndValidated() {
        String organiser = newOrganiser();
        JsonNode plain = api.post("/api/events", organiser, Map.of("name", "No details", "capacity", 5)).json();
        assertThat(plain.has("startsAt")).isFalse();
        assertThat(plain.get("online").asBoolean()).isFalse();

        assertThat(api.post("/api/events", organiser,
                Map.of("name", "Bad date", "capacity", 5, "startsAt", "next tuesday")).status()).isEqualTo(400);
        assertThat(api.post("/api/events", organiser,
                Map.of("name", "Long venue", "capacity", 5, "venue", "x".repeat(201))).status()).isEqualTo(400);
        assertThat(api.post("/api/events", organiser,
                Map.of("name", "Online", "capacity", 5, "online", true)).json().get("online").asBoolean()).isTrue();
    }
}
