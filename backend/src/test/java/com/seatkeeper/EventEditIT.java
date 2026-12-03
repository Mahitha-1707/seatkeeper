package com.seatkeeper;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.JsonNode;
import com.seatkeeper.support.Api;
import com.seatkeeper.support.IntegrationTestBase;

/**
 * V11: organisers edit their events (not capacity), close and reopen booking, give a contact for
 * questions, and admit tickets once at the door; attendees with confirmed bookings are notified
 * about changes. Every action is scoped to the owner, like the rest of the API (G4).
 */
class EventEditIT extends IntegrationTestBase {

    private Map<String, Object> details(String name) {
        Map<String, Object> body = new HashMap<>();
        body.put("name", name);
        body.put("startsAt", "2027-02-10T12:30:00Z");
        body.put("endsAt", "2027-02-10T15:00:00Z");
        body.put("venue", "Hall A");
        body.put("online", false);
        body.put("description", "Bring a laptop.");
        body.put("category", "WORKSHOP");
        body.put("contactEmail", "host@example.test");
        body.put("contactPhone", "+91 98765 43210");
        return body;
    }

    private long create(String organiser, Map<String, Object> body) {
        Map<String, Object> withCapacity = new HashMap<>(body);
        withCapacity.put("capacity", 10);
        withCapacity.put("publish", true);
        Api.Resp r = api.post("/api/events", organiser, withCapacity);
        assertThat(r.status()).as(r.raw()).isEqualTo(201);
        return r.json().get("id").asLong();
    }

    private Api.Resp put(String token, long eventId, Map<String, Object> body) {
        return api.send("PUT", "/api/events/" + eventId, token, body, Map.of());
    }

    private long book(String user, long eventId, int quantity) {
        Api.Resp h = hold(user, eventId, quantity);
        assertThat(h.status()).as(h.raw()).isEqualTo(201);
        Api.Resp c = confirm(user, h.json().get("id").asLong(), UUID.randomUUID().toString());
        assertThat(c.status()).as(c.raw()).isEqualTo(201);
        return c.json().get("bookingId").asLong();
    }

    @Test
    void organiserEditsOwnEventAndBookedAttendeesAreNotified() {
        String organiser = newOrganiser();
        long eventId = create(organiser, details("Spring workshop"));
        JsonNode created = api.get("/api/events/" + eventId, organiser).json();
        assertThat(created.get("contactEmail").asText()).isEqualTo("host@example.test");
        assertThat(created.get("contactPhone").asText()).isEqualTo("+91 98765 43210");

        String booked = newUser("booked");
        book(booked, eventId, 2);
        String cancelled = newUser("cancelled");
        long gone = book(cancelled, eventId, 1);
        api.post("/api/bookings/" + gone + "/cancel", cancelled, null);
        String holding = newUser("holding");
        assertThat(hold(holding, eventId, 1).status()).isEqualTo(201);

        // Only the event's organiser may edit it.
        assertThat(put(newOrganiser(), eventId, details("Hijack")).status()).isEqualTo(404);
        assertThat(put(booked, eventId, details("Hijack")).status()).isEqualTo(403);

        Map<String, Object> change = details("Spring workshop, part 1");
        change.put("startsAt", "2027-02-11T12:30:00Z");
        change.put("endsAt", "2027-02-11T15:00:00Z");
        change.put("venue", "Hall B");
        change.put("capacity", 999); // ignored: capacity is fixed
        Api.Resp edited = put(organiser, eventId, change);
        assertThat(edited.status()).as(edited.raw()).isEqualTo(200);
        assertThat(edited.json().get("notified").asInt()).isEqualTo(1);
        JsonNode event = edited.json().get("event");
        assertThat(event.get("name").asText()).isEqualTo("Spring workshop, part 1");
        assertThat(event.get("venue").asText()).isEqualTo("Hall B");
        assertThat(event.get("capacity").asInt()).isEqualTo(10);
        assertThat(event.has("updatedAt")).isTrue();

        JsonNode mine = api.get("/api/me/notifications", booked).json();
        assertThat(mine.get("unread").asInt()).isEqualTo(1);
        JsonNode n = mine.get("notifications").get(0);
        assertThat(n.get("eventId").asLong()).isEqualTo(eventId);
        assertThat(n.get("eventName").asText()).isEqualTo("Spring workshop, part 1");
        assertThat(n.get("read").asBoolean()).isFalse();
        Map<String, JsonNode> byField = new HashMap<>();
        n.get("changes").forEach(c -> byField.put(c.get("field").asText(), c));
        assertThat(byField.keySet()).containsExactlyInAnyOrder("name", "startsAt", "endsAt", "venue");
        assertThat(byField.get("venue").get("from").asText()).isEqualTo("Hall A");
        assertThat(byField.get("venue").get("to").asText()).isEqualTo("Hall B");
        assertThat(byField.get("startsAt").get("to").asText()).isEqualTo("2027-02-11T12:30:00Z");

        // Cancelled bookings and unconfirmed holds are not told; organisers have no notifications.
        assertThat(api.get("/api/me/notifications", cancelled).json().get("unread").asInt()).isZero();
        assertThat(api.get("/api/me/notifications", holding).json().get("unread").asInt()).isZero();
        assertThat(api.get("/api/me/notifications", organiser).status()).isEqualTo(403);

        // A change to the poster category alone, or no change at all, notifies nobody.
        change.put("category", "CODING");
        assertThat(put(organiser, eventId, change).json().get("notified").asInt()).isZero();
        assertThat(put(organiser, eventId, change).json().get("notified").asInt()).isZero();

        // Reading: another user's id changes nothing; the owner's read-all clears the count.
        long id = n.get("id").asLong();
        assertThat(api.post("/api/me/notifications/" + id + "/read", newUser("snoop"), null).json().get("marked").asInt())
                .isZero();
        assertThat(api.get("/api/me/notifications", booked).json().get("unread").asInt()).isEqualTo(1);
        assertThat(api.post("/api/me/notifications/read", booked, null).json().get("marked").asInt()).isEqualTo(1);
        JsonNode after = api.get("/api/me/notifications", booked).json();
        assertThat(after.get("unread").asInt()).isZero();
        assertThat(after.get("notifications").get(0).get("read").asBoolean()).isTrue();
    }

    @Test
    void editIsValidatedLikeCreate() {
        String organiser = newOrganiser();
        long eventId = create(organiser, details("Validated"));
        Map<String, Object> bad = details("Validated");
        bad.put("contactEmail", "not-an-email");
        assertThat(put(organiser, eventId, bad).json().get("error").asText()).isEqualTo("INVALID_CONTACT_EMAIL");
        bad = details("Validated");
        bad.put("contactPhone", "call me");
        assertThat(put(organiser, eventId, bad).json().get("error").asText()).isEqualTo("INVALID_CONTACT_PHONE");
        bad = details("Validated");
        bad.put("endsAt", "2027-02-10T11:00:00Z");
        assertThat(put(organiser, eventId, bad).json().get("error").asText()).isEqualTo("INVALID_END");
        bad = details(" ");
        assertThat(put(organiser, eventId, bad).json().get("error").asText()).isEqualTo("INVALID_NAME");
        // Clearing the optional contact is allowed.
        Map<String, Object> cleared = details("Validated");
        cleared.put("contactEmail", "");
        cleared.put("contactPhone", null);
        JsonNode event = put(organiser, eventId, cleared).json().get("event");
        assertThat(event.has("contactEmail")).isFalse();
        assertThat(event.has("contactPhone")).isFalse();
    }

    @Test
    void organiserClosesAndReopensBooking() {
        String organiser = newOrganiser();
        long eventId = createEvent(organiser, "Closable", 5);
        String early = newUser("early");
        Api.Resp open = hold(early, eventId, 1);
        assertThat(open.status()).isEqualTo(201);

        assertThat(api.post("/api/events/" + eventId + "/booking/close", newOrganiser(), null).status()).isEqualTo(404);
        assertThat(api.post("/api/events/" + eventId + "/booking/close", early, null).status()).isEqualTo(403);
        Api.Resp closed = api.post("/api/events/" + eventId + "/booking/close", organiser, null);
        assertThat(closed.status()).as(closed.raw()).isEqualTo(200);
        assertThat(closed.json().has("bookingClosedAt")).isTrue();

        Api.Resp refused = hold(newUser("late"), eventId, 1);
        assertThat(refused.status()).isEqualTo(409);
        assertThat(refused.json().get("error").asText()).isEqualTo("BOOKING_CLOSED");
        assertThat(refused.json().get("reason").asText()).isEqualTo("ORGANISER");
        Api.Resp lateConfirm = confirm(early, open.json().get("id").asLong(), UUID.randomUUID().toString());
        assertThat(lateConfirm.status()).isEqualTo(409);
        assertThat(lateConfirm.json().get("error").asText()).isEqualTo("BOOKING_CLOSED");

        Api.Resp reopened = api.post("/api/events/" + eventId + "/booking/open", organiser, null);
        assertThat(reopened.json().has("bookingClosedAt")).isFalse();
        assertThat(hold(newUser("again"), eventId, 1).status()).isEqualTo(201);
    }

    @Test
    void ticketIsAdmittedOnceAndCannotBeCancelledAfterwards() throws Exception {
        String organiser = newOrganiser();
        long eventId = create(organiser, details("Door test"));
        String user = newUser("door");
        long bookingId = book(user, eventId, 2);

        // The ticket carries the organiser's contact.
        HttpResponse<byte[]> pdf = HttpClient.newHttpClient().send(
                HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/bookings/" + bookingId + "/ticket"))
                        .header("Authorization", "Bearer " + user).build(), HttpResponse.BodyHandlers.ofByteArray());
        assertThat(pdf.statusCode()).isEqualTo(200);
        try (var doc = Loader.loadPDF(pdf.body())) {
            assertThat(new PDFTextStripper().getText(doc).replaceAll("\\s+", " "))
                    .contains("Contact the organiser: host@example.test or +91 98765 43210");
        }
        String code = jdbc.queryForObject("SELECT ticket_code FROM bookings WHERE id = ?", String.class, bookingId);

        assertThat(api.post("/api/organiser/tickets/" + code + "/check-in", newOrganiser(), null).status()).isEqualTo(404);
        assertThat(api.post("/api/organiser/tickets/" + code + "/check-in", user, null).status()).isEqualTo(403);

        Api.Resp first = api.post("/api/organiser/tickets/" + code.toLowerCase() + "/check-in", organiser, null);
        assertThat(first.status()).as(first.raw()).isEqualTo(200);
        assertThat(first.json().get("result").asText()).isEqualTo("ADMITTED");
        assertThat(first.json().get("quantity").asInt()).isEqualTo(2);
        String usedAt = first.json().get("checkedInAt").asText();

        Api.Resp second = api.post("/api/organiser/tickets/" + code + "/check-in", organiser, null);
        assertThat(second.json().get("result").asText()).isEqualTo("ALREADY_USED");
        assertThat(second.json().get("checkedInAt").asText()).isEqualTo(usedAt);

        JsonNode list = api.get("/api/organiser/events/" + eventId + "/attendees", organiser).json();
        assertThat(list.get("attendees").get(0).get("checkedInAt").asText()).isEqualTo(usedAt);

        Api.Resp cancel = api.post("/api/bookings/" + bookingId + "/cancel", user, null);
        assertThat(cancel.status()).isEqualTo(409);
        assertThat(cancel.json().get("error").asText()).isEqualTo("BOOKING_USED");
        assertThat(dbCount("SELECT COUNT(*) FROM bookings WHERE id = ? AND status = 'CONFIRMED'", bookingId)).isEqualTo(1);

        // A cancelled booking is never admitted.
        String other = newUser("other");
        long otherBooking = book(other, eventId, 1);
        api.get("/api/bookings/" + otherBooking + "/ticket", other);
        String otherCode = jdbc.queryForObject("SELECT ticket_code FROM bookings WHERE id = ?", String.class, otherBooking);
        api.post("/api/bookings/" + otherBooking + "/cancel", other, null);
        Api.Resp refused = api.post("/api/organiser/tickets/" + otherCode + "/check-in", organiser, null);
        assertThat(refused.json().get("result").asText()).isEqualTo("CANCELLED");
        assertThat(dbCount("SELECT COUNT(*) FROM bookings WHERE id = ? AND checked_in_at IS NOT NULL", otherBooking))
                .isZero();
    }
}
