package com.seatkeeper;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.JsonNode;
import com.seatkeeper.support.Api;
import com.seatkeeper.support.IntegrationTestBase;

/** Organiser attendee search and CSV export, scoped to the organiser's own events (G4). */
class AttendeeExportIT extends IntegrationTestBase {

    private String signup(String name) {
        Api.Resp r = api.post("/api/auth/signup", null,
                Map.of("email", uniqueEmail("att"), "password", "correct-horse-1", "displayName", name));
        return r.json().get("token").asText();
    }

    private void book(String token, long eventId, int seats) {
        long holdId = hold(token, eventId, seats).json().get("id").asLong();
        assertThat(confirm(token, holdId, "att-" + UUID.randomUUID()).status()).isEqualTo(201);
    }

    @Test
    void organiserSeesOnlyConfirmedAttendeesOfOwnEventAndCanSearch() {
        String organiser = newOrganiser();
        long eventId = createEvent(organiser, "Attendees", 20);
        book(signup("Asha Rao"), eventId, 2);
        book(signup("Ben Kim"), eventId, 1);
        hold(signup("Holding Only"), eventId, 1); // a hold is not an attendee
        String cancelled = signup("Cancelled Person");
        long h = hold(cancelled, eventId, 1).json().get("id").asLong();
        long b = confirm(cancelled, h, "c-" + UUID.randomUUID()).json().get("bookingId").asLong();
        api.post("/api/bookings/" + b + "/cancel", cancelled, null);

        JsonNode all = api.get("/api/organiser/events/" + eventId + "/attendees", organiser).json();
        assertThat(all.get("attendees")).hasSize(2);
        assertThat(all.get("totalSeats").asInt()).isEqualTo(3);
        JsonNode found = api.get("/api/organiser/events/" + eventId + "/attendees?q=asha", organiser).json();
        assertThat(found.get("attendees")).hasSize(1);
        assertThat(found.get("attendees").get(0).get("name").asText()).isEqualTo("Asha Rao");
        assertThat(found.get("attendees").get(0).get("reference").asText()).startsWith("SK-");
    }

    @Test
    void otherOrganisersAndAttendeesCannotSeeOrExport() {
        String organiser = newOrganiser();
        long eventId = createEvent(organiser, "Private list", 5);
        String attendee = signup("Somebody");
        book(attendee, eventId, 1);

        String other = newOrganiser();
        assertThat(api.get("/api/organiser/events/" + eventId + "/attendees", other).status()).isEqualTo(404);
        assertThat(api.get("/api/organiser/events/" + eventId + "/attendees.csv", other).status()).isEqualTo(404);
        assertThat(api.get("/api/organiser/events/" + eventId + "/attendees", attendee).status()).isEqualTo(403);
        assertThat(api.get("/api/organiser/events/" + eventId + "/attendees.csv", attendee).status()).isEqualTo(403);
        assertThat(api.get("/api/organiser/events/" + eventId + "/attendees.csv", null).status()).isEqualTo(401);
    }

    @Test
    void csvIsQuotedAndNeutralisesSpreadsheetFormulas() {
        String organiser = newOrganiser();
        long eventId = createEvent(organiser, "CSV", 5);
        book(signup("=HYPERLINK(\"http://x\")"), eventId, 1);
        book(signup("Plain, Name"), eventId, 2);

        Api.Resp csv = api.get("/api/organiser/events/" + eventId + "/attendees.csv", organiser);
        assertThat(csv.status()).isEqualTo(200);
        assertThat(csv.header("Content-Type")).startsWith("text/csv");
        assertThat(csv.header("Content-Disposition")).contains("attachment").contains("event-" + eventId);
        String[] lines = csv.raw().split("\r\n");
        assertThat(lines[0]).isEqualTo("reference,name,email,seats,booked_at_utc,checked_in_at_utc");
        assertThat(lines[1]).endsWith(","); // not checked in yet: empty last column
        assertThat(lines).hasSize(3);
        assertThat(csv.raw()).contains("\"'=HYPERLINK(\"\"http://x\"\")\"");
        assertThat(csv.raw()).contains("\"Plain, Name\"");
    }
}
