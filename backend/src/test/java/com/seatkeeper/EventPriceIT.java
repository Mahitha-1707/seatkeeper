package com.seatkeeper;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Map;
import java.util.UUID;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.JsonNode;
import com.seatkeeper.support.Api;
import com.seatkeeper.support.IntegrationTestBase;

/** An event's price (V12) is shown, printed and collected at the venue; the app takes no payment. */
class EventPriceIT extends IntegrationTestBase {

    private Api.Resp create(String organiser, Object price) {
        return api.post("/api/events", organiser, Map.of("name", "Priced", "capacity", 5, "publish", true, "price", price));
    }

    @Test
    void priceIsStoredValidatedAndOptional() {
        String organiser = newOrganiser();
        assertThat(create(organiser, 500).json().get("price").asInt()).isEqualTo(500);
        assertThat(create(organiser, -1).json().get("error").asText()).isEqualTo("INVALID_PRICE");
        assertThat(create(organiser, 100_001).json().get("error").asText()).isEqualTo("INVALID_PRICE");
        assertThat(create(organiser, 99.5).status()).isEqualTo(400);
        long free = createEvent(organiser, "No price given", 5);
        assertThat(api.get("/api/events/" + free, organiser).json().get("price").asInt()).isZero();
    }

    @Test
    void ticketAndDoorCheckShowWhatToCollectAndAPriceChangeIsNotified() throws Exception {
        String organiser = newOrganiser();
        long eventId = create(organiser, 500).json().get("id").asLong();
        String user = newUser("payer");
        Api.Resp h = hold(user, eventId, 2);
        long bookingId = confirm(user, h.json().get("id").asLong(), UUID.randomUUID().toString()).json().get("bookingId").asLong();
        assertThat(api.get("/api/me/bookings", user).json().get("events").get(String.valueOf(eventId)).get("price").asInt())
                .isEqualTo(500);

        HttpResponse<byte[]> pdf = HttpClient.newHttpClient().send(
                HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/bookings/" + bookingId + "/ticket"))
                        .header("Authorization", "Bearer " + user).build(), HttpResponse.BodyHandlers.ofByteArray());
        try (var doc = Loader.loadPDF(pdf.body())) {
            assertThat(new PDFTextStripper().getText(doc)).contains("1,000 at the venue").doesNotContain("No payment required");
        }
        String code = jdbc.queryForObject("SELECT ticket_code FROM bookings WHERE id = ?", String.class, bookingId);
        assertThat(api.post("/api/organiser/tickets/" + code + "/check-in", organiser, null).json().get("amountDue").asInt())
                .isEqualTo(1000);

        // An edit without a price keeps it; a new price is announced to people who booked.
        assertThat(api.send("PUT", "/api/events/" + eventId, organiser, Map.of("name", "Priced"), Map.of())
                .json().get("event").get("price").asInt()).isEqualTo(500);
        assertThat(api.send("PUT", "/api/events/" + eventId, organiser, Map.of("name", "Priced", "price", 750), Map.of())
                .json().get("notified").asInt()).isEqualTo(1);
        JsonNode change = api.get("/api/me/notifications", user).json().get("notifications").get(0).get("changes").get(0);
        assertThat(change.get("field").asText()).isEqualTo("price");
        assertThat(change.get("from").asText() + " to " + change.get("to").asText()).isEqualTo("500 to 750");
    }
}
