package com.seatkeeper;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.JsonNode;
import com.seatkeeper.support.Api;
import com.seatkeeper.support.IntegrationTestBase;

/** The optional category (V9) only chooses the poster artwork; it is stored, validated and returned. */
class EventCategoryIT extends IntegrationTestBase {

    @Test
    void categoryIsOptionalValidatedAndReturned() {
        String organiser = newOrganiser();
        Api.Resp tagged = api.post("/api/events", organiser,
                Map.of("name", "Folded paper workshop", "capacity", 4, "category", "WORKSHOP", "publish", true));
        assertThat(tagged.status()).as(tagged.raw()).isEqualTo(201);
        long taggedId = tagged.json().get("id").asLong();
        assertThat(tagged.json().get("category").asText()).isEqualTo("WORKSHOP");

        long plainId = createEvent(organiser, "Uncategorised event", 4);
        JsonNode plain = api.get("/api/events/" + plainId, organiser).json().path("category");
        assertThat(plain.isMissingNode() || plain.isNull()).isTrue();

        Api.Resp bad = api.post("/api/events", organiser, Map.of("name", "Bad", "capacity", 4, "category", "RAVE"));
        assertThat(bad.status()).isEqualTo(400);
        assertThat(bad.json().get("error").asText()).isEqualTo("INVALID_CATEGORY");

        // My bookings carries display details for the user's own events only.
        String user = newUser("category");
        Api.Resp h = hold(user, taggedId, 2);
        assertThat(h.status()).as(h.raw()).isEqualTo(201);
        JsonNode events = api.get("/api/me/bookings", user).json().get("events");
        assertThat(events.get(String.valueOf(taggedId)).get("category").asText()).isEqualTo("WORKSHOP");
        assertThat(events.has(String.valueOf(plainId))).isFalse();

        Api.Resp c = confirm(user, h.json().get("id").asLong(), UUID.randomUUID().toString());
        assertThat(c.status()).as(c.raw()).isEqualTo(201);
        assertThat(api.get("/api/me/bookings", newUser("other")).json().get("events").size()).isZero();
    }
}
