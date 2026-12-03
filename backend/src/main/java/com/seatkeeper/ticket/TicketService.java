package com.seatkeeper.ticket;

import java.security.SecureRandom;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Locale;
import java.util.Optional;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Service;

import com.seatkeeper.auth.AuthUser;
import com.seatkeeper.common.ApiException;
import com.seatkeeper.common.Times;

/**
 * Data for the downloadable ticket, read from the booking, its event and its attendee, and the
 * booking's entry code. Every lookup is scoped: an attendee reaches only bookings whose user_id is
 * theirs, and an organiser checks only codes for events they created. Anything else is "not found",
 * the same answer as for an id that does not exist.
 */
@Service
public class TicketService {

    /** No 0/O, 1/I: codes are read aloud and typed at the door. 32 symbols, 12 of them: 60 bits. */
    private static final String ALPHABET = "23456789ABCDEFGHJKLMNPQRSTUVWXYZ";
    private static final int CODE_ATTEMPTS = 3;

    private final JdbcTemplate jdbc;
    private final SecureRandom random = new SecureRandom();

    public TicketService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Everything printed on one ticket. Nullable fields are printed as "to be announced". */
    public record TicketData(long bookingId, int quantity, String status, Instant bookedAt, String ticketCode,
                             long eventId, String eventName, Instant startsAt, Instant endsAt, String venue,
                             boolean online, String attendeeName, String attendeeEmail, Instant checkedInAt,
                             String contactEmail, String contactPhone, int price) {

        /** Rupees to collect at the venue for the whole booking; 0 for a free event. */
        public long amountDue() {
            return (long) price * quantity;
        }

        public String bookingRef() {
            return ref(bookingId);
        }
    }

    /**
     * What an organiser sees when checking a code at the door. {@code result} is set by check-in:
     * ADMITTED (marked used now), ALREADY_USED (used before, at {@code checkedInAt}) or CANCELLED.
     */
    public record CheckView(String bookingRef, long eventId, String eventName, String attendeeName,
                            int quantity, String status, Instant startsAt, Instant checkedInAt, String result,
                            long amountDue) {
    }

    private static final String SELECT = """
            SELECT b.id, b.quantity, b.status, b.created_at, b.ticket_code, b.checked_in_at,
                   e.id AS event_id, e.name, e.starts_at, e.ends_at, e.venue, e.is_online,
                   e.contact_email, e.contact_phone, e.price,
                   u.display_name, u.email
            FROM bookings b
            JOIN events e ON e.id = b.event_id
            JOIN users u ON u.id = b.user_id
            """;

    private static final RowMapper<TicketData> ROW = (rs, i) -> new TicketData(
            rs.getLong("id"), rs.getInt("quantity"), rs.getString("status"),
            Times.utc(rs.getObject("created_at", LocalDateTime.class)), rs.getString("ticket_code"),
            rs.getLong("event_id"), rs.getString("name"),
            Times.utc(rs.getObject("starts_at", LocalDateTime.class)),
            Times.utc(rs.getObject("ends_at", LocalDateTime.class)),
            rs.getString("venue"), rs.getBoolean("is_online"),
            rs.getString("display_name"), rs.getString("email"),
            Times.utc(rs.getObject("checked_in_at", LocalDateTime.class)),
            rs.getString("contact_email"), rs.getString("contact_phone"), rs.getInt("price"));

    /**
     * The attendee's own confirmed booking, with its entry code (created on first use).
     * Another user's booking, or one that does not exist: 404. A cancelled booking: 409, because a
     * ticket for it would not admit anyone.
     */
    public TicketData ticketFor(AuthUser me, long bookingId) {
        TicketData data = load(me, bookingId).orElseThrow(TicketService::notFound);
        if (!"CONFIRMED".equals(data.status())) {
            throw new ApiException(HttpStatus.CONFLICT, "BOOKING_CANCELLED",
                    "This booking was cancelled, so it has no ticket.");
        }
        if (data.ticketCode() != null) {
            return data;
        }
        for (int attempt = 0; attempt < CODE_ATTEMPTS; attempt++) {
            try {
                // Only the first download writes a code; later and concurrent ones keep that code.
                jdbc.update("UPDATE bookings SET ticket_code = ? WHERE id = ? AND user_id = ? AND ticket_code IS NULL",
                        newCode(), bookingId, me.id());
                break;
            } catch (DuplicateKeyException collision) {
                // Another booking already has this code (about 1 in 10^18): draw again.
            }
        }
        TicketData withCode = load(me, bookingId).orElseThrow(TicketService::notFound);
        if (withCode.ticketCode() == null) {
            throw new ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "TICKET_UNAVAILABLE",
                    "The ticket could not be created. Please try again.");
        }
        return withCode;
    }

    /** Organisers only (SecurityConfig), and only for their own events. */
    public CheckView check(AuthUser me, String rawCode) {
        String code = normalise(rawCode);
        if (code == null) {
            throw ApiException.notFound("TICKET_NOT_FOUND", "No ticket with this code for your events.");
        }
        return jdbc.query(SELECT + " WHERE b.ticket_code = ? AND e.created_by = ?", ROW, code, me.id())
                .stream().findFirst()
                .map(t -> view(t, null))
                .orElseThrow(() -> ApiException.notFound("TICKET_NOT_FOUND", "No ticket with this code for your events."));
    }

    /**
     * Organisers only (SecurityConfig), own events: admits the ticket, marking it used. A ticket is
     * admitted once. The conditional UPDATE is atomic, so two door staff checking the same code at
     * the same moment get one ADMITTED and one ALREADY_USED. A cancelled booking is never admitted.
     */
    public CheckView checkIn(AuthUser me, String rawCode) {
        String code = normalise(rawCode);
        TicketData before = code == null ? null : jdbc.query(SELECT + " WHERE b.ticket_code = ? AND e.created_by = ?",
                ROW, code, me.id()).stream().findFirst().orElse(null);
        if (before == null) {
            throw ApiException.notFound("TICKET_NOT_FOUND", "No ticket with this code for your events.");
        }
        int admitted = jdbc.update("""
                UPDATE bookings SET checked_in_at = UTC_TIMESTAMP(6)
                WHERE id = ? AND status = 'CONFIRMED' AND checked_in_at IS NULL
                """, before.bookingId());
        TicketData after = jdbc.query(SELECT + " WHERE b.id = ?", ROW, before.bookingId()).get(0);
        String result = admitted == 1 ? "ADMITTED" : "CONFIRMED".equals(after.status()) ? "ALREADY_USED" : "CANCELLED";
        return view(after, result);
    }

    private static CheckView view(TicketData t, String result) {
        return new CheckView(t.bookingRef(), t.eventId(), t.eventName(), t.attendeeName(), t.quantity(), t.status(),
                t.startsAt(), t.checkedInAt(), result, t.amountDue());
    }

    private Optional<TicketData> load(AuthUser me, long bookingId) {
        return jdbc.query(SELECT + " WHERE b.id = ? AND b.user_id = ?", ROW, bookingId, me.id()).stream().findFirst();
    }

    private String newCode() {
        StringBuilder sb = new StringBuilder(14);
        for (int i = 0; i < 12; i++) {
            if (i > 0 && i % 4 == 0) {
                sb.append('-');
            }
            sb.append(ALPHABET.charAt(random.nextInt(ALPHABET.length())));
        }
        return sb.toString();
    }

    /** Accepts the code as printed, typed in lower case, without dashes, or as the full QR text. */
    static String normalise(String raw) {
        if (raw == null) {
            return null;
        }
        String s = raw.trim().toUpperCase(Locale.ROOT);
        int colon = s.lastIndexOf(':');
        if (colon >= 0) {
            s = s.substring(colon + 1);
        }
        s = s.replaceAll("[^0-9A-Z]", "");
        if (s.length() != 12) {
            return null;
        }
        return s.substring(0, 4) + "-" + s.substring(4, 8) + "-" + s.substring(8);
    }

    /** The QR payload: the app name, the booking reference and the entry code. */
    public static String qrText(TicketData t) {
        return "SEATKEEPER:" + t.bookingRef() + ":" + t.ticketCode();
    }

    public static String ref(long bookingId) {
        return "SK-" + String.format(Locale.ROOT, "%06d", bookingId);
    }

    private static ApiException notFound() {
        return ApiException.notFound("BOOKING_NOT_FOUND", "Booking not found.");
    }
}
