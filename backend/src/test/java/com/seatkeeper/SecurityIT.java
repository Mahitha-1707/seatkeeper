package com.seatkeeper;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.JsonNode;
import com.seatkeeper.support.Api;
import com.seatkeeper.support.IntegrationTestBase;

/** Authentication, roles, ownership (G4) and input validation, through direct API requests. */
class SecurityIT extends IntegrationTestBase {

    @Test
    void unauthenticatedRequestsAreBlocked() {
        String organiser = newOrganiser();
        long eventId = createEvent(organiser, "Auth workshop", 3);
        String owner = newUser("owner");
        long holdId = hold(owner, eventId, 1).json().get("id").asLong();

        assertThat(api.get("/api/events", null).status()).isEqualTo(401);
        assertThat(api.get("/api/events/" + eventId, null).status()).isEqualTo(401);
        assertThat(hold(null, eventId, 1).status()).isEqualTo(401);
        assertThat(confirm(null, holdId, "anon-" + UUID.randomUUID()).status()).isEqualTo(401);
        assertThat(api.post("/api/holds/" + holdId + "/cancel", null, null).status()).isEqualTo(401);
        assertThat(api.get("/api/me/bookings", null).status()).isEqualTo(401);
        assertThat(api.post("/api/events", null, Map.of("name", "x", "capacity", 1)).status()).isEqualTo(401);
        assertThat(api.get("/api/events", "not-a-real-token").status()).isEqualTo(401);
        assertThat(dbAvailable(eventId)).isEqualTo(2);
    }

    @Test
    void signupCannotInventARoleAndAttendeesCannotCreateEvents() {
        // Only the two public roles exist; anything else is refused rather than silently mapped.
        for (String role : new String[]{"ADMIN", "ROLE_ORGANISER", "organiser-plus"}) {
            Api.Resp bad = api.post("/api/auth/signup", null, Map.of(
                    "email", uniqueEmail("sneaky"), "password", "correct-horse-1", "role", role));
            assertThat(bad.status()).as(role).isEqualTo(400);
            assertThat(bad.json().get("error").asText()).isEqualTo("INVALID_ROLE");
        }
        Api.Resp r = api.post("/api/auth/signup", null, Map.of(
                "email", uniqueEmail("attendee"), "password", "correct-horse-1", "role", "ATTENDEE"));
        assertThat(r.status()).isEqualTo(201);
        assertThat(r.json().get("user").get("role").asText()).isEqualTo("USER");
        String token = r.json().get("token").asText();
        Api.Resp create = api.post("/api/events", token, Map.of("name", "Not allowed", "capacity", 10));
        assertThat(create.status()).isEqualTo(403);
    }

    @Test
    void otherUsersIdsCannotBeConfirmedOrCancelled() {
        String organiser = newOrganiser();
        long eventId = createEvent(organiser, "Ownership workshop", 5);
        String alice = newUser("alice");
        String mallory = newUser("mallory");

        // One active hold per user per event: book first, then hold again.
        long aliceHold2 = hold(alice, eventId, 1).json().get("id").asLong();
        long aliceBooking = confirm(alice, aliceHold2, "alice-" + UUID.randomUUID()).json().get("bookingId").asLong();
        long aliceHold = hold(alice, eventId, 2).json().get("id").asLong();

        Api.Resp c = confirm(mallory, aliceHold, "mallory-" + UUID.randomUUID());
        assertThat(c.status()).isEqualTo(404);
        assertThat(api.post("/api/holds/" + aliceHold + "/cancel", mallory, null).status()).isEqualTo(404);
        assertThat(api.post("/api/bookings/" + aliceBooking + "/cancel", mallory, null).status()).isEqualTo(404);

        assertThat(jdbc.queryForObject("SELECT status FROM holds WHERE id = ?", String.class, aliceHold)).isEqualTo("HELD");
        assertThat(jdbc.queryForObject("SELECT status FROM bookings WHERE id = ?", String.class, aliceBooking))
                .isEqualTo("CONFIRMED");
        assertThat(dbCount("SELECT COUNT(*) FROM bookings WHERE hold_id = ?", aliceHold)).isZero();
        assertThat(dbAvailable(eventId)).isEqualTo(2);

        // My Bookings: each user sees only their own rows.
        long malloryHold = hold(mallory, eventId, 1).json().get("id").asLong();
        JsonNode aliceView = api.get("/api/me/bookings", alice).json();
        JsonNode malloryView = api.get("/api/me/bookings", mallory).json();
        assertThat(ids(aliceView.get("holds"))).containsExactly(aliceHold);
        assertThat(ids(aliceView.get("bookings"))).containsExactly(aliceBooking);
        assertThat(ids(malloryView.get("holds"))).containsExactly(malloryHold);
        assertThat(ids(malloryView.get("bookings"))).isEmpty();
    }

    @Test
    void logoutRevokesTheToken() {
        String token = newUser("logout");
        assertThat(api.get("/api/auth/me", token).status()).isEqualTo(200);
        assertThat(api.post("/api/auth/logout", token, null).status()).isEqualTo(204);
        assertThat(api.get("/api/auth/me", token).status()).isEqualTo(401);
    }

    @Test
    void loginRejectsWrongPasswordAndStoresOnlyAHash() {
        String email = uniqueEmail("login");
        api.post("/api/auth/signup", null, Map.of("email", email, "password", "correct-horse-1"));
        assertThat(api.post("/api/auth/login", null, Map.of("email", email, "password", "wrong-password")).status())
                .isEqualTo(401);
        assertThat(api.post("/api/auth/login", null, Map.of("email", email.toUpperCase(), "password", "correct-horse-1"))
                .status()).isEqualTo(200);
        String hash = jdbc.queryForObject("SELECT password_hash FROM users WHERE email = ?", String.class, email);
        assertThat(hash).startsWith("$2a$").doesNotContain("correct-horse-1");
        assertThat(api.post("/api/auth/signup", null, Map.of("email", email, "password", "correct-horse-1")).status())
                .isEqualTo(409);
    }

    @Test
    void inputValidation() {
        String organiser = newOrganiser();
        assertThat(api.post("/api/events", organiser, "{\"name\":\"Bad\",\"capacity\":2.5}").status()).isEqualTo(400);
        assertThat(api.post("/api/events", organiser, "{\"name\":\"Bad\",\"capacity\":\"3\"}").status()).isEqualTo(400);
        assertThat(api.post("/api/events", organiser, Map.of("name", "Bad", "capacity", 0)).status()).isEqualTo(400);
        assertThat(api.post("/api/events", organiser, Map.of("name", " ", "capacity", 3)).status()).isEqualTo(400);

        long eventId = createEvent(organiser, "Validation workshop", 3);
        String user = newUser("valid");
        assertThat(hold(user, eventId, 0).status()).isEqualTo(400);
        assertThat(hold(user, eventId, 4).status()).isEqualTo(400);
        assertThat(api.post("/api/events/" + eventId + "/holds", user, "{\"quantity\":1.5}").status()).isEqualTo(400);
        assertThat(hold(user, 999_999_999L, 1).status()).isEqualTo(404);

        long holdId = hold(user, eventId, 3).json().get("id").asLong();
        assertThat(api.post("/api/holds/" + holdId + "/confirm", user, null).status()).isEqualTo(400);
        assertThat(confirm(user, holdId, "short").status()).isEqualTo(400);
        assertThat(dbAvailable(eventId)).isZero();
    }

    private static List<Long> ids(JsonNode array) {
        List<Long> out = new ArrayList<>();
        array.forEach(n -> out.add(n.get("id").asLong()));
        return out;
    }
}
