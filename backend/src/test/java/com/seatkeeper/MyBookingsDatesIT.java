package com.seatkeeper;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.JsonNode;
import com.seatkeeper.support.Api;
import com.seatkeeper.support.IntegrationTestBase;

/** My Bookings carries each event's start time, so the UI can show the date and split upcoming from previous. */
class MyBookingsDatesIT extends IntegrationTestBase {

    private JsonNode bookingFor(String token, long eventId) {
        for (JsonNode b : api.get("/api/me/bookings", token).json().get("bookings")) {
            if (b.get("eventId").asLong() == eventId) {
                return b;
            }
        }
        return null;
    }

    private void book(String token, long eventId) {
        Api.Resp h = hold(token, eventId, 1);
        assertThat(h.status()).as(h.raw()).isEqualTo(201);
        Api.Resp c = confirm(token, h.json().get("id").asLong(), UUID.randomUUID().toString());
        assertThat(c.status()).as(c.raw()).isEqualTo(201);
    }

    @Test
    void bookingsIncludeTheEventStartTimeOrNullWhenNotSet() {
        String organiser = newOrganiser();
        Api.Resp dated = api.post("/api/events", organiser, Map.of("name", "Dated workshop", "capacity", 5,
                "startsAt", "2030-03-15T09:30:00Z", "publish", true));
        assertThat(dated.status()).as(dated.raw()).isEqualTo(201);
        long datedId = dated.json().get("id").asLong();
        long undatedId = createEvent(organiser, "Undated workshop", 5);

        String user = newUser("dates");
        book(user, datedId);
        book(user, undatedId);

        assertThat(bookingFor(user, datedId).get("startsAt").asText()).isEqualTo("2030-03-15T09:30:00Z");
        // No date: the field is absent (null values are omitted from JSON), which the UI reads as "to be announced".
        JsonNode undated = bookingFor(user, undatedId).path("startsAt");
        assertThat(undated.isMissingNode() || undated.isNull()).isTrue();
    }
}
