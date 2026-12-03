package com.seatkeeper.ticket;

import java.awt.geom.AffineTransform;
import java.awt.geom.PathIterator;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.text.BreakIterator;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.EnumMap;
import java.util.GregorianCalendar;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDDocumentInformation;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.WriterException;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel;

/**
 * Draws one booking's admission ticket as a one-page A4 PDF: a ticket card (navy header, ivory
 * body, perforated stub with the entry QR code) and short instructions below it. Everything is
 * vector, so it prints sharply and zooms cleanly on a phone. The page itself stays white to save ink.
 */
public final class TicketPdf {

    private static final float W = PDRectangle.A4.getWidth();   // 595
    private static final float M = 40;                          // page margin
    private static final float CARD_X = M;
    private static final float CARD_W = W - 2 * M;               // 515
    private static final float CARD_TOP = 802;
    private static final float HEADER_H = 58;
    private static final float STUB_W = 165;
    private static final float PERF_X = CARD_X + CARD_W - STUB_W;
    private static final float MAIN_X = CARD_X + 22;
    private static final float MAIN_W = PERF_X - MAIN_X - 20;    // 308
    private static final float COL2_X = MAIN_X + MAIN_W / 2 + 6;

    // Brand colours (0-255): midnight, ivory, marigold, coral, and print-safe text tones.
    private static final int[] NAVY = {10, 16, 32};
    private static final int[] IVORY = {255, 245, 228};
    private static final int[] MARIGOLD = {255, 198, 74};
    private static final int[] CORAL = {255, 113, 91};
    private static final int[] INK = {10, 16, 32};
    private static final int[] MUTED = {84, 94, 114};
    private static final int[] LINE = {214, 200, 176};
    private static final int[] MINT_INK = {22, 110, 72};
    private static final int[] WHITE = {255, 255, 255};
    private static final int[] SOFT_WHITE = {185, 198, 216};

    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("EEEE, d MMMM yyyy", Locale.ENGLISH);
    private static final DateTimeFormatter SHORT_DATE = DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH);
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH);
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("d MMM yyyy, h:mm a", Locale.ENGLISH);
    /** The zone's name at that moment, such as IST, GMT or BST (so daylight saving is right). */
    private static final DateTimeFormatter ZONE_NAME = DateTimeFormatter.ofPattern("zzz", Locale.ENGLISH);

    private final PDFont bold = new PDType1Font(Standard14Fonts.FontName.HELVETICA_BOLD);
    private final PDFont regular = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
    private final PDFont mono = new PDType1Font(Standard14Fonts.FontName.COURIER_BOLD);

    private PDPageContentStream cs;

    private TicketPdf() {
    }

    /** Renders the ticket. Times are shown in {@code zone}, which the browser supplies. */
    public static byte[] render(TicketService.TicketData t, ZoneId zone, Instant issuedAt) {
        return new TicketPdf().draw(t, zone, issuedAt);
    }

    private byte[] draw(TicketService.TicketData t, ZoneId zone, Instant issuedAt) {
        try (PDDocument doc = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            PDPage page = new PDPage(PDRectangle.A4);
            doc.addPage(page);
            info(doc, t, issuedAt);
            String zoneLabel = ZONE_NAME.format((t.startsAt() == null ? issuedAt : t.startsAt()).atZone(zone));
            try (PDPageContentStream stream = new PDPageContentStream(doc, page)) {
                cs = stream;
                float cardBottom = card(t, zone, zoneLabel);
                notes(t, zone, zoneLabel, issuedAt, cardBottom - 34);
                footer();
            }
            doc.save(out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private void info(PDDocument doc, TicketService.TicketData t, Instant issuedAt) {
        PDDocumentInformation info = doc.getDocumentInformation();
        info.setTitle("Ticket " + t.bookingRef() + ": " + t.eventName().replaceAll("\\p{Cntrl}", " "));
        info.setAuthor("SeatKeeper by OrbitQo");
        info.setSubject("Admission ticket");
        Calendar created = new GregorianCalendar(TimeZone.getTimeZone("UTC"));
        created.setTimeInMillis(issuedAt.toEpochMilli());
        info.setCreationDate(created);
    }

    // ---------------------------------------------------------------- the ticket card

    private float card(TicketService.TicketData t, ZoneId zone, String zoneLabel) throws IOException {
        // Lay out the main column first so the card can be exactly as tall as its content.
        List<String> nameLines = wrap(bold, 22, t.eventName(), MAIN_W, 3);
        List<Field[]> rows = List.of(
                new Field[] {new Field("DATE", dateText(t, zone)), new Field("TIME", timeText(t, zone))},
                new Field[] {new Field("VENUE", placeText(t))},
                new Field[] {new Field("ATTENDEE", t.attendeeName()), new Field("TICKET TYPE", "General admission")},
                new Field[] {new Field("TICKETS", admits(t.quantity())), new Field("PAYMENT",
                        t.amountDue() == 0 ? "No payment required" : rupees(t.amountDue()) + " at the venue")},
                new Field[] {new Field("BOOKED ON", stamp(t.bookedAt(), zone)), new Field("STATUS", "Confirmed")});

        float headerBottom = CARD_TOP - HEADER_H;
        float y = headerBottom - 30;
        float mainHeight = 30 + 16 + nameLines.size() * 26 + 10;
        List<Float> rowHeights = new ArrayList<>();
        for (Field[] row : rows) {
            int lines = 1;
            for (Field f : row) {
                float width = row.length == 1 ? MAIN_W : MAIN_W / 2 - 8;
                lines = Math.max(lines, wrap(regular, 11, f.value(), width, 2).size());
            }
            float h = 26 + lines * 14;
            rowHeights.add(h);
            mainHeight += h;
        }
        float stubHeight = 286;
        float cardBottom = headerBottom - Math.max(mainHeight + 8, stubHeight);

        // Card body, header band, perforation.
        fill(IVORY);
        roundRect(CARD_X, cardBottom, CARD_W, CARD_TOP - cardBottom, 12);
        cs.fill();
        fill(NAVY);
        topRoundRect(CARD_X, headerBottom, CARD_W, HEADER_H, 12);
        cs.fill();
        fill(CORAL);
        cs.addRect(CARD_X, headerBottom - 4, PERF_X - CARD_X, 4);
        cs.fill();
        fill(MARIGOLD);
        cs.addRect(PERF_X, headerBottom - 4, CARD_X + CARD_W - PERF_X, 4);
        cs.fill();
        header(t);

        stroke(LINE);
        cs.setLineWidth(1.2f);
        cs.setLineDashPattern(new float[] {4, 4}, 0);
        cs.moveTo(PERF_X, cardBottom + 14);
        cs.lineTo(PERF_X, headerBottom - 10);
        cs.stroke();
        cs.setLineDashPattern(new float[] {}, 0);
        fill(WHITE);
        circle(PERF_X, cardBottom, 9);
        cs.fill();
        circle(PERF_X, CARD_TOP, 9);
        cs.fill();

        // Main column: event name, then the field grid.
        text(bold, 7.5f, MUTED, MAIN_X, y, "EVENT");
        y -= 26;
        for (String line : nameLines) {
            text(bold, 22, INK, MAIN_X, y, line);
            y -= 26;
        }
        y -= 4;
        for (int r = 0; r < rows.size(); r++) {
            Field[] row = rows.get(r);
            stroke(LINE);
            cs.setLineWidth(0.6f);
            cs.moveTo(MAIN_X, y + 8);
            cs.lineTo(MAIN_X + MAIN_W, y + 8);
            cs.stroke();
            for (int c = 0; c < row.length; c++) {
                float x = c == 0 ? MAIN_X : COL2_X;
                float width = row.length == 1 ? MAIN_W : MAIN_W / 2 - 8;
                text(bold, 7.5f, MUTED, x, y - 8, row[c].label());
                int[] colour = "STATUS".equals(row[c].label()) ? MINT_INK : INK;
                PDFont font = "STATUS".equals(row[c].label()) ? bold : regular;
                float ly = y - 23;
                for (String line : wrap(font, 11, row[c].value(), width, 2)) {
                    text(font, 11, colour, x, ly, line);
                    ly -= 14;
                }
            }
            y -= rowHeights.get(r);
        }

        stub(t, headerBottom);
        return cardBottom;
    }

    private void header(TicketService.TicketData t) throws IOException {
        float mid = CARD_TOP - HEADER_H / 2;
        mark(MAIN_X, mid - 13.5f, 0.5f);
        text(bold, 17, WHITE, MAIN_X + 38, mid - 6, "SeatKeeper");
        text(regular, 8.5f, SOFT_WHITE, MAIN_X + 38 + width(bold, 17, "SeatKeeper") + 6, mid - 5.5f, "by OrbitQo");

        float right = CARD_X + CARD_W - 22;
        String kind = "ADMISSION TICKET";
        text(bold, 10, MARIGOLD, right - width(bold, 10, kind), mid + 2, kind);
        String id = "Ticket ID " + t.bookingRef();
        text(regular, 9, SOFT_WHITE, right - width(regular, 9, id), mid - 11, id);
    }

    /**
     * The SeatKeeper mark (as in the site's Wordmark): a theatre seat whose backrest is a notched
     * ticket. It is 56 by 54 units, scaled by {@code s}, with its bottom left corner at x, y.
     */
    private void mark(float x, float y, float s) throws IOException {
        fill(MARIGOLD);
        topRoundRect(x + 9 * s, y + 22 * s, 38 * s, 32 * s, 7 * s);  // backrest
        cs.fill();
        roundRect(x, y + 5 * s, 56 * s, 13 * s, 4 * s);              // seat
        cs.fill();
        for (int side = 0; side < 2; side++) {
            roundRect(x + side * 50 * s, y + 9 * s, 6 * s, 23 * s, 3 * s); // armrest
            cs.fill();
            cs.addRect(x + (9 + side * 32) * s, y, 6 * s, 6 * s);          // foot
            cs.fill();
        }
        fill(NAVY);
        circle(x + 9 * s, y + 37 * s, 4.5f * s);
        cs.fill();
        circle(x + 47 * s, y + 37 * s, 4.5f * s);
        cs.fill();
    }

    private void stub(TicketService.TicketData t, float headerBottom) throws IOException {
        float cx = PERF_X + STUB_W / 2;
        float y = headerBottom - 30;
        centred(bold, 7.5f, MUTED, cx, y, "ADMIT");
        y -= 32;
        centred(bold, 30, INK, cx, y, Integer.toString(t.quantity()));
        y -= 14;

        float size = 116;
        float qrTop = y;
        qr(TicketService.qrText(t), cx - size / 2, qrTop - size, size);
        y = qrTop - size - 20;
        centred(bold, 7.5f, MUTED, cx, y, "ENTRY CODE");
        y -= 16;
        centred(mono, 12.5f, INK, cx, y, t.ticketCode());
        y -= 22;
        centred(bold, 7.5f, MUTED, cx, y, "TICKET ID");
        y -= 14;
        centred(bold, 11, INK, cx, y, t.bookingRef());
    }

    /** The QR code as vector squares: no image, so it stays crisp when printed or zoomed. */
    private void qr(String payload, float x, float y, float size) throws IOException {
        Map<EncodeHintType, Object> hints = new EnumMap<>(EncodeHintType.class);
        hints.put(EncodeHintType.ERROR_CORRECTION, ErrorCorrectionLevel.M);
        hints.put(EncodeHintType.MARGIN, 0);
        hints.put(EncodeHintType.CHARACTER_SET, "UTF-8");
        BitMatrix m;
        try {
            m = new QRCodeWriter().encode(payload, BarcodeFormat.QR_CODE, 0, 0, hints);
        } catch (WriterException e) {
            throw new IllegalStateException("QR encoding failed", e);
        }
        float quiet = 8;
        fill(WHITE);
        cs.addRect(x - quiet, y - quiet, size + 2 * quiet, size + 2 * quiet);
        cs.fill();
        float cell = size / m.getWidth();
        fill(INK);
        for (int row = 0; row < m.getHeight(); row++) {
            for (int col = 0; col < m.getWidth(); col++) {
                if (m.get(col, row)) {
                    cs.addRect(x + col * cell, y + size - (row + 1) * cell, cell + 0.02f, cell + 0.02f);
                }
            }
        }
        cs.fill();
    }

    // ---------------------------------------------------------------- notes and footer

    private void notes(TicketService.TicketData t, ZoneId zone, String zoneLabel, Instant issuedAt, float top)
            throws IOException {
        float y = top;
        text(bold, 12, INK, M, y, "How to use this ticket");
        y -= 20;
        String[] lines = {
            "Show the QR code, or read out the entry code, at the entrance. It admits "
                    + admits(t.quantity()).toLowerCase(Locale.ENGLISH) + ".",
            "This ticket is valid while booking " + t.bookingRef() + " is confirmed. If you cancel the booking in"
                    + " My bookings, this ticket stops working.",
            "All times are shown in the " + zone.getId() + " time zone (" + zoneLabel + ").",
            t.amountDue() == 0 ? null : "Payment of " + rupees(t.amountDue()) + " (" + rupees(t.price())
                    + " per seat) is collected at the venue. Nothing is charged online.",
            contactLine(t),
            "Issued to " + t.attendeeName() + " (" + t.attendeeEmail() + ") on " + stamp(issuedAt, zone) + ".",
        };
        for (String line : lines) {
            if (line == null) {
                continue;
            }
            fill(MARIGOLD);
            cs.addRect(M, y + 2.5f, 5, 5);
            cs.fill();
            for (String part : wrap(regular, 10, line, CARD_W - 16, 3)) {
                text(regular, 10, MUTED, M + 14, y, part);
                y -= 14;
            }
            y -= 4;
        }
    }

    private void footer() throws IOException {
        stroke(LINE);
        cs.setLineWidth(0.6f);
        cs.moveTo(M, 58);
        cs.lineTo(W - M, 58);
        cs.stroke();
        text(regular, 8.5f, MUTED, M, 44, "SeatKeeper by OrbitQo  ·  seatkeeper.orbitqo.in");
        String right = "Keep this ticket private: anyone with the code can use it.";
        text(regular, 8.5f, MUTED, W - M - width(regular, 8.5f, right), 44, right);
    }

    // ---------------------------------------------------------------- text values

    private static String dateText(TicketService.TicketData t, ZoneId zone) {
        return t.startsAt() == null ? "To be announced" : DATE.format(t.startsAt().atZone(zone));
    }

    private static String timeText(TicketService.TicketData t, ZoneId zone) {
        if (t.startsAt() == null) {
            return "To be announced";
        }
        ZonedDateTime start = t.startsAt().atZone(zone);
        if (t.endsAt() == null) {
            return TIME.format(start) + " " + ZONE_NAME.format(start) + " (end time not announced)";
        }
        ZonedDateTime end = t.endsAt().atZone(zone);
        String endText = TIME.format(end);
        if (!end.toLocalDate().equals(start.toLocalDate())) {
            endText += " on " + SHORT_DATE.format(end);
        }
        return TIME.format(start) + " to " + endText + " " + ZONE_NAME.format(end);
    }

    private static String placeText(TicketService.TicketData t) {
        if (t.online() && t.venue() != null) {
            return "Online and " + t.venue();
        }
        if (t.online()) {
            return "Online";
        }
        return t.venue() == null ? "Venue to be announced" : t.venue();
    }

    /** The organiser's contact for questions, when they gave one; null leaves the line out. */
    private static String contactLine(TicketService.TicketData t) {
        if (t.contactEmail() == null && t.contactPhone() == null) {
            return null;
        }
        String how = t.contactEmail() != null && t.contactPhone() != null
                ? t.contactEmail() + " or " + t.contactPhone()
                : t.contactEmail() != null ? t.contactEmail() : t.contactPhone();
        return "Questions about the event? Contact the organiser: " + how + ".";
    }

    /** Rupees with Indian digit grouping: 1,000 and 1,00,000. */
    static String rupees(long amount) {
        String digits = Long.toString(amount);
        if (digits.length() <= 3) {
            return "\u20B9" + digits;
        }
        int split = digits.length() - 3;
        return "\u20B9" + digits.substring(0, split).replaceAll("(?<=\\d)(?=(\\d\\d)+$)", ",") + "," + digits.substring(split);
    }

    private static String admits(int quantity) {
        return quantity == 1 ? "1 person" : quantity + " people";
    }

    private static String stamp(Instant at, ZoneId zone) {
        ZonedDateTime local = at.atZone(zone);
        return STAMP.format(local) + " " + ZONE_NAME.format(local);
    }

    private record Field(String label, String value) {
    }

    // ---------------------------------------------------------------- drawing helpers

    private void text(PDFont font, float size, int[] colour, float x, float y, String value) throws IOException {
        fill(colour);
        float at = x;
        for (TicketText.Run run : TicketText.runs(font, TicketText.clean(font, value))) {
            if (run.glyphs() == null) {
                cs.beginText();
                cs.setFont(font, size);
                cs.newLineAtOffset(at, y);
                cs.showText(run.text());
                cs.endText();
            } else {
                outline(run, size, colour, at, y, font == bold && !run.emoji());
            }
            at += (float) (run.width(font) * size);
        }
    }

    /** Draws a shaped run as filled outlines; a thin stroke thickens the regular weight for bold text. */
    private void outline(TicketText.Run run, float size, int[] colour, float x, float y, boolean heavy)
            throws IOException {
        float scale = size / TicketText.Run.unitsPerEm();
        PathIterator path = run.outline().getPathIterator(new AffineTransform(scale, 0, 0, -scale, x, y));
        if (path.isDone()) {
            return; // only spaces
        }
        float[] c = new float[6];
        float px = 0;
        float py = 0;
        for (; !path.isDone(); path.next()) {
            switch (path.currentSegment(c)) {
                case PathIterator.SEG_MOVETO -> {
                    cs.moveTo(c[0], c[1]);
                    px = c[0];
                    py = c[1];
                }
                case PathIterator.SEG_LINETO -> {
                    cs.lineTo(c[0], c[1]);
                    px = c[0];
                    py = c[1];
                }
                case PathIterator.SEG_QUADTO -> {
                    // PDF has only cubic curves; this is the same curve with two control points.
                    cs.curveTo(px + 2f / 3 * (c[0] - px), py + 2f / 3 * (c[1] - py),
                            c[2] + 2f / 3 * (c[0] - c[2]), c[3] + 2f / 3 * (c[1] - c[3]), c[2], c[3]);
                    px = c[2];
                    py = c[3];
                }
                case PathIterator.SEG_CUBICTO -> {
                    cs.curveTo(c[0], c[1], c[2], c[3], c[4], c[5]);
                    px = c[4];
                    py = c[5];
                }
                default -> cs.closePath();
            }
        }
        if (heavy) {
            stroke(colour);
            cs.setLineJoinStyle(1);
            cs.setLineWidth(size * 0.03f);
            cs.fillAndStroke();
        } else {
            cs.fill();
        }
    }

    private void centred(PDFont font, float size, int[] colour, float cx, float y, String value) throws IOException {
        text(font, size, colour, cx - width(font, size, value) / 2, y, value);
    }

    private static float width(PDFont font, float size, String value) throws IOException {
        double ems = 0;
        for (TicketText.Run run : TicketText.runs(font, TicketText.clean(font, value))) {
            ems += run.width(font);
        }
        return (float) (ems * size);
    }

    /** Word-wraps to {@code maxWidth}; after {@code maxLines} the last line ends with an ellipsis. */
    static List<String> wrap(PDFont font, float size, String value, float maxWidth, int maxLines) throws IOException {
        List<String> lines = new ArrayList<>();
        String rest = TicketText.clean(font, value).trim();
        while (!rest.isEmpty()) {
            if (lines.size() == maxLines - 1) {
                lines.add(ellipsize(font, size, rest, maxWidth));
                return lines;
            }
            int cut = rest.length();
            while (width(font, size, rest.substring(0, cut)) > maxWidth) {
                int space = rest.lastIndexOf(' ', cut - 1);
                int shorter = space > 0 ? space : previousCharacter(rest, cut); // a long word is broken mid-word
                if (shorter <= 0) {
                    break;
                }
                cut = shorter;
            }
            lines.add(rest.substring(0, cut).trim());
            rest = rest.substring(cut).trim();
        }
        if (lines.isEmpty()) {
            lines.add("");
        }
        return lines;
    }

    private static String ellipsize(PDFont font, float size, String value, float maxWidth) throws IOException {
        if (width(font, size, value) <= maxWidth) {
            return value;
        }
        String s = value;
        while (!s.isEmpty() && width(font, size, s + "...") > maxWidth) {
            s = s.substring(0, previousCharacter(s, s.length()));
        }
        return s.trim() + "...";
    }

    /** Where the character before {@code end} starts, counting a letter and its vowel signs as one. */
    private static int previousCharacter(String s, int end) {
        BreakIterator characters = BreakIterator.getCharacterInstance(Locale.ROOT);
        characters.setText(s);
        return Math.max(0, characters.preceding(end));
    }

    private void fill(int[] rgb) throws IOException {
        cs.setNonStrokingColor(rgb[0] / 255f, rgb[1] / 255f, rgb[2] / 255f);
    }

    private void stroke(int[] rgb) throws IOException {
        cs.setStrokingColor(rgb[0] / 255f, rgb[1] / 255f, rgb[2] / 255f);
    }

    private static final float K = 0.5523f; // Bezier constant for quarter circles

    private void circle(float cx, float cy, float r) throws IOException {
        float k = K * r;
        cs.moveTo(cx + r, cy);
        cs.curveTo(cx + r, cy + k, cx + k, cy + r, cx, cy + r);
        cs.curveTo(cx - k, cy + r, cx - r, cy + k, cx - r, cy);
        cs.curveTo(cx - r, cy - k, cx - k, cy - r, cx, cy - r);
        cs.curveTo(cx + k, cy - r, cx + r, cy - k, cx + r, cy);
        cs.closePath();
    }

    private void roundRect(float x, float y, float w, float h, float r) throws IOException {
        float k = K * r;
        cs.moveTo(x + r, y);
        cs.lineTo(x + w - r, y);
        cs.curveTo(x + w - r + k, y, x + w, y + r - k, x + w, y + r);
        cs.lineTo(x + w, y + h - r);
        cs.curveTo(x + w, y + h - r + k, x + w - r + k, y + h, x + w - r, y + h);
        cs.lineTo(x + r, y + h);
        cs.curveTo(x + r - k, y + h, x, y + h - r + k, x, y + h - r);
        cs.lineTo(x, y + r);
        cs.curveTo(x, y + r - k, x + r - k, y, x + r, y);
        cs.closePath();
    }

    /** Rounded top corners only, for the header band. */
    private void topRoundRect(float x, float y, float w, float h, float r) throws IOException {
        float k = K * r;
        cs.moveTo(x, y);
        cs.lineTo(x + w, y);
        cs.lineTo(x + w, y + h - r);
        cs.curveTo(x + w, y + h - r + k, x + w - r + k, y + h, x + w - r, y + h);
        cs.lineTo(x + r, y + h);
        cs.curveTo(x + r - k, y + h, x, y + h - r + k, x, y + h - r);
        cs.closePath();
    }
}
