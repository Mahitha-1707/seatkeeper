package com.seatkeeper;

import static org.assertj.core.api.Assertions.assertThat;

import java.awt.image.BufferedImage;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;

import com.google.zxing.BinaryBitmap;
import com.google.zxing.RGBLuminanceSource;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.qrcode.QRCodeReader;
import com.seatkeeper.support.Api;
import com.seatkeeper.support.IntegrationTestBase;

/**
 * The downloadable ticket: built from the stored booking, event and attendee; only for the owner's
 * confirmed bookings; one stable entry code per booking, printed and encoded in a QR code that
 * decodes back to it; and an organiser-only check of that code for their own events.
 */
class TicketDownloadIT extends IntegrationTestBase {

    private static final HttpClient CLIENT = HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1).connectTimeout(Duration.ofSeconds(10)).build();

    private record Pdf(int status, String contentType, String disposition, byte[] body) {
    }

    private Pdf download(String token, long bookingId, String tz) throws Exception {
        String path = "/api/bookings/" + bookingId + "/ticket" + (tz == null ? "" : "?tz=" + tz);
        var builder = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).GET();
        if (token != null) {
            builder.header("Authorization", "Bearer " + token);
        }
        HttpResponse<byte[]> res = CLIENT.send(builder.build(), HttpResponse.BodyHandlers.ofByteArray());
        return new Pdf(res.statusCode(), res.headers().firstValue("Content-Type").orElse(""),
                res.headers().firstValue("Content-Disposition").orElse(""), res.body());
    }

    private long book(String user, long eventId, int quantity) {
        Api.Resp h = hold(user, eventId, quantity);
        assertThat(h.status()).as(h.raw()).isEqualTo(201);
        Api.Resp c = confirm(user, h.json().get("id").asLong(), UUID.randomUUID().toString());
        assertThat(c.status()).as(c.raw()).isEqualTo(201);
        return c.json().get("bookingId").asLong();
    }

    private static String text(byte[] pdf) throws Exception {
        try (PDDocument doc = Loader.loadPDF(pdf)) {
            assertThat(doc.getNumberOfPages()).isEqualTo(1);
            return new PDFTextStripper().getText(doc);
        }
    }

    private static String decodeQr(byte[] pdf) throws Exception {
        try (PDDocument doc = Loader.loadPDF(pdf)) {
            BufferedImage img = new PDFRenderer(doc).renderImageWithDPI(0, 150);
            int[] pixels = img.getRGB(0, 0, img.getWidth(), img.getHeight(), null, 0, img.getWidth());
            var bitmap = new BinaryBitmap(new HybridBinarizer(
                    new RGBLuminanceSource(img.getWidth(), img.getHeight(), pixels)));
            return new QRCodeReader().decode(bitmap).getText();
        }
    }

    private long createDetailedEvent(String organiser, String name) {
        Map<String, Object> body = new HashMap<>();
        body.put("name", name);
        body.put("capacity", 10);
        body.put("startsAt", "2027-01-15T13:00:00Z");
        body.put("endsAt", "2027-01-15T15:00:00Z");
        body.put("venue", "OrbitQo Hall, Bengaluru");
        body.put("publish", true);
        Api.Resp r = api.post("/api/events", organiser, body);
        assertThat(r.status()).as(r.raw()).isEqualTo(201);
        assertThat(r.json().get("endsAt").asText()).isEqualTo("2027-01-15T15:00:00Z");
        return r.json().get("id").asLong();
    }

    @Test
    void ticketCarriesTheStoredDetailsAndAWorkingQrCode() throws Exception {
        String organiser = newOrganiser();
        long eventId = createDetailedEvent(organiser, "Type on Screens");
        String user = named("Asha Verma");
        long bookingId = book(user, eventId, 2);

        Pdf pdf = download(user, bookingId, "Asia/Kolkata");
        assertThat(pdf.status()).isEqualTo(200);
        assertThat(pdf.contentType()).isEqualTo("application/pdf");
        String ref = String.format("SK-%06d", bookingId);
        assertThat(pdf.disposition()).contains("attachment").contains("SeatKeeper-ticket-" + ref + ".pdf");
        assertThat(new String(pdf.body(), 0, 5)).isEqualTo("%PDF-");

        String code = jdbc.queryForObject("SELECT ticket_code FROM bookings WHERE id = ?", String.class, bookingId);
        assertThat(code).matches("[2-9A-HJ-NP-Z]{4}-[2-9A-HJ-NP-Z]{4}-[2-9A-HJ-NP-Z]{4}");

        String text = text(pdf.body());
        assertThat(text)
                .contains("Type on Screens")
                .contains("Asha Verma")
                .contains(ref)
                .contains(code)
                .contains("Friday, 15 January 2027")
                .contains("6:30 PM to 8:30 PM IST")   // 13:00 to 15:00 UTC in India
                .contains("OrbitQo Hall, Bengaluru")
                .contains("General admission")
                .contains("2 people")
                .contains("No payment required")
                .contains("Confirmed");
        assertThat(decodeQr(pdf.body())).isEqualTo("SEATKEEPER:" + ref + ":" + code);

        // The code is written once: a second download prints the same code.
        Pdf again = download(user, bookingId, null);
        assertThat(again.status()).isEqualTo(200);
        assertThat(text(again.body())).contains(code).contains("1:00 PM to 3:00 PM UTC");

        // Every booking gets its own code.
        String secondUser = newUser("second");
        long second = book(secondUser, eventId, 1);
        assertThat(download(secondUser, second, null).status()).isEqualTo(200);
        String secondCode = jdbc.queryForObject("SELECT ticket_code FROM bookings WHERE id = ?", String.class, second);
        assertThat(secondCode).isNotNull().isNotEqualTo(code);
    }

    @Test
    void onlyTheOwnerCanDownloadAndOnlyWhileConfirmed() throws Exception {
        String organiser = newOrganiser();
        long eventId = createEvent(organiser, "Private tickets", 5);
        String owner = newUser("owner");
        long bookingId = book(owner, eventId, 1);

        assertThat(download(null, bookingId, null).status()).isEqualTo(401);
        assertThat(download(newUser("stranger"), bookingId, null).status()).isEqualTo(404);
        assertThat(download(organiser, bookingId, null).status()).isEqualTo(403);
        assertThat(download(owner, 999_999_999L, null).status()).isEqualTo(404);
        Pdf badZone = download(owner, bookingId, "Mars/Olympus");
        assertThat(badZone.status()).isEqualTo(400);
        assertThat(new String(badZone.body())).contains("INVALID_TIMEZONE");
        // Nothing above wrote a code: only the owner's successful download does.
        assertThat(dbCount("SELECT COUNT(*) FROM bookings WHERE id = ? AND ticket_code IS NOT NULL", bookingId)).isZero();

        // An event with no date, venue or end time still renders, saying what is not announced.
        Pdf undated = download(owner, bookingId, null);
        assertThat(undated.status()).isEqualTo(200);
        assertThat(text(undated.body())).contains("To be announced").contains("Venue to be announced").contains("1 person");

        Api.Resp cancel = api.post("/api/bookings/" + bookingId + "/cancel", owner, null);
        assertThat(cancel.status()).as(cancel.raw()).isEqualTo(200);
        Pdf cancelled = download(owner, bookingId, null);
        assertThat(cancelled.status()).isEqualTo(409);
        assertThat(new String(cancelled.body())).contains("BOOKING_CANCELLED");
    }

    @Test
    void unusualCharactersDoNotBreakTheTicket() throws Exception {
        String organiser = newOrganiser();
        String name = "Café night – काव्य ✨ " + "widescreen ".repeat(14);
        long eventId = createEvent(organiser, name, 5);
        String user = named("Zoë");
        long bookingId = book(user, eventId, 1);
        Pdf pdf = download(user, bookingId, "Europe/London");
        assertThat(pdf.status()).isEqualTo(200);
        assertThat(text(pdf.body())).contains("Café night").contains("Zoë").contains("...")
                .doesNotContain("?"); // the Hindi word and the symbol are drawn, not replaced
    }

    @Test
    void organiserChecksCodesForTheirOwnEventsOnly() throws Exception {
        String organiser = newOrganiser();
        long eventId = createEvent(organiser, "Door check", 5);
        String user = named("Door Guest");
        long bookingId = book(user, eventId, 3);
        assertThat(download(user, bookingId, null).status()).isEqualTo(200);
        String code = jdbc.queryForObject("SELECT ticket_code FROM bookings WHERE id = ?", String.class, bookingId);

        Api.Resp ok = api.get("/api/organiser/tickets/" + code.toLowerCase().replace("-", ""), organiser);
        assertThat(ok.status()).as(ok.raw()).isEqualTo(200);
        assertThat(ok.json().get("bookingRef").asText()).isEqualTo(String.format("SK-%06d", bookingId));
        assertThat(ok.json().get("attendeeName").asText()).isEqualTo("Door Guest");
        assertThat(ok.json().get("quantity").asInt()).isEqualTo(3);
        assertThat(ok.json().get("status").asText()).isEqualTo("CONFIRMED");

        assertThat(api.get("/api/organiser/tickets/" + code, newOrganiser()).status()).isEqualTo(404);
        assertThat(api.get("/api/organiser/tickets/" + code, user).status()).isEqualTo(403);
        assertThat(api.get("/api/organiser/tickets/NOT-A-CODE", organiser).status()).isEqualTo(404);

        // A cancelled booking's code is reported as cancelled, so the door can refuse it.
        api.post("/api/bookings/" + bookingId + "/cancel", user, null);
        assertThat(api.get("/api/organiser/tickets/" + code, organiser).json().get("status").asText())
                .isEqualTo("CANCELLED");
    }

    @Test
    void endTimeIsOptionalAndMustFollowTheStart() {
        String organiser = newOrganiser();
        Api.Resp before = api.post("/api/events", organiser, Map.of("name", "Backwards", "capacity", 2,
                "startsAt", "2027-01-15T13:00:00Z", "endsAt", "2027-01-15T12:00:00Z"));
        assertThat(before.status()).isEqualTo(400);
        assertThat(before.json().get("error").asText()).isEqualTo("INVALID_END");

        Api.Resp noStart = api.post("/api/events", organiser, Map.of("name", "No start", "capacity", 2,
                "endsAt", "2027-01-15T12:00:00Z"));
        assertThat(noStart.status()).isEqualTo(400);
        assertThat(noStart.json().get("error").asText()).isEqualTo("INVALID_END");

        long plain = createEvent(organiser, "No end", 2);
        assertThat(api.get("/api/events/" + plain, organiser).json().has("endsAt")).isFalse();
    }

    /** A new attendee whose display name (printed on the ticket) is {@code displayName}. */
    private String named(String displayName) {
        Api.Resp r = api.post("/api/auth/signup", null, Map.of("email", uniqueEmail("ticket"),
                "password", "correct-horse-1", "displayName", displayName));
        assertThat(r.status()).as(r.raw()).isEqualTo(201);
        return r.json().get("token").asText();
    }
}
