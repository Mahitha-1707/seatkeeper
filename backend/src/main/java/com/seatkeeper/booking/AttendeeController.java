package com.seatkeeper.booking;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.seatkeeper.auth.AuthUser;
import com.seatkeeper.common.ApiException;
import com.seatkeeper.common.Times;

/**
 * Attendee list and CSV export for one event. ROLE_ORGANISER is required (SecurityConfig) and the
 * event must have been created by the caller; any other event id is reported as not found (G4).
 * Only confirmed bookings are attendees.
 */
@RestController
public class AttendeeController {

    private final JdbcTemplate jdbc;

    public AttendeeController(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public record Attendee(long bookingId, String reference, String name, String email, int seats,
                           java.time.Instant bookedAt, java.time.Instant checkedInAt) {
    }

    @GetMapping("/api/organiser/events/{eventId}/attendees")
    public Map<String, Object> list(@AuthenticationPrincipal AuthUser me, @PathVariable long eventId,
                                    @RequestParam(required = false) String q) {
        List<Attendee> rows = attendees(me, eventId, q);
        return Map.of("attendees", rows, "totalSeats", rows.stream().mapToInt(Attendee::seats).sum());
    }

    @GetMapping("/api/organiser/events/{eventId}/attendees.csv")
    public ResponseEntity<byte[]> csv(@AuthenticationPrincipal AuthUser me, @PathVariable long eventId,
                                      @RequestParam(required = false) String q) {
        List<Attendee> rows = attendees(me, eventId, q);
        StringBuilder out = new StringBuilder("reference,name,email,seats,booked_at_utc,checked_in_at_utc\r\n");
        for (Attendee a : rows) {
            out.append(cell(a.reference())).append(',').append(cell(a.name())).append(',')
               .append(cell(a.email())).append(',').append(a.seats()).append(',')
               .append(a.bookedAt()).append(',')
               .append(a.checkedInAt() == null ? "" : a.checkedInAt().toString()).append("\r\n");
        }
        return ResponseEntity.ok()
                .contentType(new MediaType("text", "csv", StandardCharsets.UTF_8))
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"event-" + eventId + "-attendees.csv\"")
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .body(out.toString().getBytes(StandardCharsets.UTF_8));
    }

    private List<Attendee> attendees(AuthUser me, long eventId, String q) {
        Integer owned = jdbc.queryForObject("SELECT COUNT(*) FROM events WHERE id = ? AND created_by = ?",
                Integer.class, eventId, me.id());
        if (owned == null || owned == 0) {
            throw ApiException.notFound("EVENT_NOT_FOUND", "Event not found.");
        }
        StringBuilder sql = new StringBuilder("""
                SELECT b.id, u.display_name, u.email, b.quantity, b.created_at, b.checked_in_at
                FROM bookings b JOIN users u ON u.id = b.user_id
                WHERE b.event_id = ? AND b.status = 'CONFIRMED'
                """);
        List<Object> args = new ArrayList<>(List.of(eventId));
        if (q != null && !q.isBlank()) {
            String term = q.trim();
            if (term.length() > 100) {
                throw ApiException.badRequest("INVALID_QUERY", "Search text must be 100 characters or fewer.");
            }
            String like = "%" + term.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
            sql.append(" AND (u.display_name LIKE ? OR u.email LIKE ?)");
            args.add(like);
            args.add(like);
        }
        sql.append(" ORDER BY b.created_at, b.id");
        return jdbc.query(sql.toString(), (rs, i) -> new Attendee(rs.getLong("id"),
                String.format("SK-%06d", rs.getLong("id")), rs.getString("display_name"), rs.getString("email"),
                rs.getInt("quantity"), Times.utc(rs.getObject("created_at", LocalDateTime.class)),
                Times.utc(rs.getObject("checked_in_at", LocalDateTime.class))), args.toArray());
    }

    /**
     * RFC 4180 quoting, plus a leading apostrophe on values that a spreadsheet would treat as a
     * formula (=, +, -, @, tab, carriage return), so an attendee's name cannot run in Excel.
     */
    static String cell(String value) {
        String v = value == null ? "" : value;
        if (!v.isEmpty() && "=+-@\t\r".indexOf(v.charAt(0)) >= 0) {
            v = "'" + v;
        }
        return "\"" + v.replace("\"", "\"\"") + "\"";
    }
}
