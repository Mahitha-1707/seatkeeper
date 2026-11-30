package com.seatkeeper;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.seatkeeper.support.Api;
import com.seatkeeper.support.IntegrationTestBase;

/**
 * Two account types, chosen at signup and enforced on the server: organisers manage events and
 * can browse them; attendees hold, confirm and cancel seats. Each side is refused the other's actions.
 */
class RolesIT extends IntegrationTestBase {

    private Api.Resp signup(String role) {
        return api.post("/api/auth/signup", null, Map.of("email", uniqueEmail(role.toLowerCase()),
                "password", "correct-horse-1", "displayName", role, "role", role));
    }

    @Test
    void organiserSignupCreatesAnOrganiserWhoCanCreateAndBrowseButNotBook() {
        Api.Resp r = signup("ORGANISER");
        assertThat(r.status()).as(r.raw()).isEqualTo(201);
        assertThat(r.json().get("user").get("role").asText()).isEqualTo("ORGANISER");
        String organiser = r.json().get("token").asText();

        long eventId = createEvent(organiser, "Organiser-only checks", 5);
        assertThat(api.get("/api/events?size=50", organiser).status()).isEqualTo(200);
        assertThat(api.get("/api/events/" + eventId, organiser).status()).isEqualTo(200);

        // Every booking action is refused for an organiser, and inventory is untouched.
        assertThat(hold(organiser, eventId, 1).status()).isEqualTo(403);
        assertThat(api.get("/api/me/bookings", organiser).status()).isEqualTo(403);
        assertThat(apiAvailable(organiser, eventId)).isEqualTo(5);
        assertThat(dbAvailable(eventId)).isEqualTo(5);
    }

    @Test
    void organisersCannotConfirmOrCancelAttendeeHoldsOrBookings() {
        String organiser = signup("ORGANISER").json().get("token").asText();
        long eventId = createEvent(organiser, "Cross-role checks", 5);
        String attendee = newUser("attendee");
        long holdId = hold(attendee, eventId, 2).json().get("id").asLong();

        assertThat(confirm(organiser, holdId, UUID.randomUUID().toString()).status()).isEqualTo(403);
        assertThat(api.post("/api/holds/" + holdId + "/cancel", organiser, null).status()).isEqualTo(403);

        long bookingId = confirm(attendee, holdId, UUID.randomUUID().toString()).json().get("bookingId").asLong();
        assertThat(api.post("/api/bookings/" + bookingId + "/cancel", organiser, null).status()).isEqualTo(403);
        assertThat(dbAvailable(eventId)).isEqualTo(3);
    }

    @Test
    void attendeesBookButCannotCreateOrPublishOrSeeAttendees() {
        Api.Resp r = signup("ATTENDEE");
        assertThat(r.json().get("user").get("role").asText()).isEqualTo("USER");
        String attendee = r.json().get("token").asText();
        String organiser = newOrganiser();
        long draft = createDraft(organiser, "Attendee-side checks", 4);

        assertThat(api.post("/api/events", attendee, Map.of("name", "Nope", "capacity", 3)).status()).isEqualTo(403);
        assertThat(api.post("/api/events/" + draft + "/publish", attendee, null).status()).isEqualTo(403);
        assertThat(api.get("/api/organiser/events", attendee).status()).isEqualTo(403);
        assertThat(api.get("/api/organiser/events/" + draft + "/attendees", attendee).status()).isEqualTo(403);

        long eventId = createEvent(organiser, "Attendee books", 4);
        assertThat(hold(attendee, eventId, 1).status()).isEqualTo(201);
        assertThat(api.get("/api/me/bookings", attendee).status()).isEqualTo(200);
    }

    @Test
    void forbiddenResponsesExplainTheAccountType() {
        String organiser = signup("ORGANISER").json().get("token").asText();
        long eventId = createEvent(organiser, "Message check", 2);
        Api.Resp r = hold(organiser, eventId, 1);
        assertThat(r.json().get("error").asText()).isEqualTo("FORBIDDEN");
        assertThat(r.json().get("message").asText()).contains("attendees book seats");
    }
}
