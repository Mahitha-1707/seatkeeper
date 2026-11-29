package com.seatkeeper;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.JsonNode;
import com.seatkeeper.support.Api;
import com.seatkeeper.support.IntegrationTestBase;

/** GET /api/events search, date filters and pagination. Each test uses a unique name token. */
class EventSearchIT extends IntegrationTestBase {

    private long event(String organiser, String name, String startsAt, String venue, boolean publish) {
        Map<String, Object> body = new HashMap<>();
        body.put("name", name);
        body.put("capacity", 10);
        body.put("publish", publish);
        if (startsAt != null) {
            body.put("startsAt", startsAt);
        }
        if (venue != null) {
            body.put("venue", venue);
        }
        Api.Resp r = api.post("/api/events", organiser, body);
        assertThat(r.status()).as(r.raw()).isEqualTo(201);
        return r.json().get("id").asLong();
    }

    private JsonNode list(String token, String query) {
        Api.Resp r = api.get("/api/events?" + query, token);
        assertThat(r.status()).as(r.raw()).isEqualTo(200);
        return r.json();
    }

    private static String enc(String s) {
        return URLEncoder.encode(s, StandardCharsets.UTF_8);
    }

    private static List<Long> ids(JsonNode body) {
        List<Long> out = new ArrayList<>();
        body.get("events").forEach(n -> out.add(n.get("id").asLong()));
        return out;
    }

    @Test
    void searchMatchesNameOrVenueAndOnlyPublishedEvents() {
        String organiser = newOrganiser();
        String user = newUser("searcher");
        String token = "zq" + UUID.randomUUID().toString().substring(0, 8);
        long byName = event(organiser, "Kotlin " + token + " workshop", null, null, true);
        long byVenue = event(organiser, "Design review", null, "Hall " + token, true);
        long draft = event(organiser, "Draft " + token, null, null, false);

        JsonNode body = list(user, "q=" + enc(token.toUpperCase()));
        assertThat(ids(body)).containsExactlyInAnyOrder(byName, byVenue).doesNotContain(draft);
        assertThat(body.get("total").asLong()).isEqualTo(2);
    }

    @Test
    void wildcardCharactersAreMatchedLiterally() {
        String organiser = newOrganiser();
        String user = newUser("literal");
        String token = "lit" + UUID.randomUUID().toString().substring(0, 8);
        long withPercent = event(organiser, token + " 100% hands-on", null, null, true);
        event(organiser, token + " 100 seats", null, null, true);
        assertThat(ids(list(user, "q=" + enc(token + " 100%")))).containsExactly(withPercent);
        assertThat(list(user, "q=" + enc("_" + token)).get("total").asLong()).isZero();
    }

    @Test
    void dateFiltersUseStartTimeAndExcludeUndatedEvents() {
        String organiser = newOrganiser();
        String user = newUser("dates");
        String token = "dt" + UUID.randomUUID().toString().substring(0, 8);
        long early = event(organiser, token + " early", "2027-01-05T04:00:00Z", null, true);
        long late = event(organiser, token + " late", "2027-02-10T04:00:00Z", null, true);
        long undated = event(organiser, token + " undated", null, null, true);

        assertThat(ids(list(user, "q=" + token + "&from=2027-02-01T00:00:00Z"))).containsExactly(late);
        assertThat(ids(list(user, "q=" + token + "&to=2027-02-01T00:00:00Z"))).containsExactly(early);
        assertThat(ids(list(user, "q=" + token))).containsExactly(early, late, undated);
        assertThat(api.get("/api/events?from=yesterday", user).status()).isEqualTo(400);
    }

    @Test
    void paginationIsStableAndReportsTotal() {
        String organiser = newOrganiser();
        String user = newUser("pages");
        String token = "pg" + UUID.randomUUID().toString().substring(0, 8);
        List<Long> created = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            created.add(event(organiser, token + " session " + i, "2027-03-0" + (i + 1) + "T05:00:00Z", null, true));
        }
        JsonNode p0 = list(user, "q=" + token + "&size=2&page=0");
        JsonNode p1 = list(user, "q=" + token + "&size=2&page=1");
        JsonNode p2 = list(user, "q=" + token + "&size=2&page=2");
        assertThat(p0.get("total").asLong()).isEqualTo(5);
        List<Long> all = new ArrayList<>();
        all.addAll(ids(p0));
        all.addAll(ids(p1));
        all.addAll(ids(p2));
        assertThat(all).containsExactlyElementsOf(created); // soonest first, no gaps or repeats
        assertThat(api.get("/api/events?size=51", user).status()).isEqualTo(400);
        assertThat(api.get("/api/events?page=-1", user).status()).isEqualTo(400);
        assertThat(list(user, "q=" + enc("x".repeat(100))).get("total").asLong()).isZero();
        assertThat(api.get("/api/events?q=" + "x".repeat(101), user).status()).isEqualTo(400);
    }
}
