package com.seatkeeper;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.JsonNode;
import com.seatkeeper.support.Api;
import com.seatkeeper.support.IntegrationTestBase;

/** Event lifecycle and organiser scoping (G4): drafts are private, only the creator can publish. */
class PublishIT extends IntegrationTestBase {

    @Test
    void draftsAreInvisibleUntilTheirOrganiserPublishesThem() {
        String organiser = newOrganiser();
        String attendee = newUser("attendee");
        String uniqueName = "Draft workshop " + java.util.UUID.randomUUID();
        long draft = createDraft(organiser, uniqueName, 8);
        String search = "/api/events?q=" + java.net.URLEncoder.encode(uniqueName, java.nio.charset.StandardCharsets.UTF_8);

        assertThat(ids(api.get(search, attendee).json().get("events"))).doesNotContain(draft);
        assertThat(api.get("/api/events/" + draft, attendee).status()).isEqualTo(404);
        assertThat(hold(attendee, draft, 1).status()).isEqualTo(404);
        assertThat(api.get("/api/events/" + draft, organiser).status()).isEqualTo(200);

        // Attendees cannot publish; another organiser cannot see or publish it.
        assertThat(api.post("/api/events/" + draft + "/publish", attendee, null).status()).isEqualTo(403);
        String other = newOrganiser();
        assertThat(api.post("/api/events/" + draft + "/publish", other, null).status()).isEqualTo(404);
        assertThat(api.get("/api/organiser/events", attendee).status()).isEqualTo(403);

        Api.Resp published = api.post("/api/events/" + draft + "/publish", organiser, null);
        assertThat(published.json().get("status").asText()).isEqualTo("PUBLISHED");
        assertThat(api.post("/api/events/" + draft + "/publish", organiser, null).status()).isEqualTo(200);
        assertThat(ids(api.get(search, attendee).json().get("events"))).contains(draft);
        assertThat(hold(attendee, draft, 1).status()).isEqualTo(201);
    }

    @Test
    void organiserDashboardShowsOwnEventsWithRealBreakdown() {
        String organiser = newOrganiser();
        long eventId = createEvent(organiser, "Breakdown", 12);
        long draft = createDraft(organiser, "Still a draft", 5);
        hold(newUser("h"), eventId, 3);
        String booker = newUser("b");
        long toConfirm = hold(booker, eventId, 2).json().get("id").asLong();
        confirm(booker, toConfirm, "breakdown-" + eventId);

        JsonNode mine = api.get("/api/organiser/events", organiser).json().get("events");
        assertThat(mine).hasSize(2);
        JsonNode row = null;
        for (JsonNode n : mine) {
            if (n.get("event").get("id").asLong() == eventId) {
                row = n;
            }
        }
        assertThat(row).isNotNull();
        assertThat(row.get("held").asLong()).isEqualTo(3);
        assertThat(row.get("booked").asLong()).isEqualTo(2);
        assertThat(row.get("event").get("available").asLong()).isEqualTo(7).isEqualTo(dbAvailable(eventId));
        assertThat(ids(api.get("/api/organiser/events", newOrganiser()).json().get("events"))).doesNotContain(eventId, draft);
    }

    @Test
    void eventDetailsAreOptionalAndValidated() {
        String organiser = newOrganiser();
        JsonNode created = api.post("/api/events", organiser, Map.of("name", "Detailed", "capacity", 5,
                "startsAt", "2026-12-10T09:30:00Z", "venue", "Room 4", "online", false, "publish", true)).json();
        assertThat(created.get("status").asText()).isEqualTo("PUBLISHED");
        assertThat(created.get("startsAt").asText()).isEqualTo("2026-12-10T09:30:00Z");
        assertThat(created.get("venue").asText()).isEqualTo("Room 4");
        assertThat(api.post("/api/events", organiser,
                Map.of("name", "Bad date", "capacity", 5, "startsAt", "next tuesday")).status()).isEqualTo(400);
        assertThat(api.post("/api/events", organiser,
                Map.of("name", "Long venue", "capacity", 5, "venue", "x".repeat(201))).status()).isEqualTo(400);
    }

    private static List<Long> ids(JsonNode array) {
        List<Long> out = new ArrayList<>();
        array.forEach(n -> out.add(n.has("event") ? n.get("event").get("id").asLong() : n.get("id").asLong()));
        return out;
    }
}
