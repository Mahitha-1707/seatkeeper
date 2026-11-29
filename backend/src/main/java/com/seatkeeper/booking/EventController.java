package com.seatkeeper.booking;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import com.seatkeeper.auth.AuthUser;
import com.seatkeeper.common.ApiException;
import com.seatkeeper.common.Times;

/**
 * Events. Capacity is fixed at creation: there is no endpoint that updates it.
 * Attendees see only PUBLISHED events; organisers also see their own drafts.
 */
@RestController
public class EventController {

    public static final int MAX_CAPACITY = 100_000;

    private static final String HELD = """
            COALESCE((SELECT SUM(h.quantity) FROM holds h
                      WHERE h.event_id = e.id AND h.status = 'HELD' AND h.expires_at > UTC_TIMESTAMP(6)), 0)""";
    private static final String BOOKED = """
            COALESCE((SELECT SUM(b.quantity) FROM bookings b
                      WHERE b.event_id = e.id AND b.status = 'CONFIRMED'), 0)""";

    /**
     * One statement per list: UTC_TIMESTAMP(6) is evaluated once per statement in MySQL, so every
     * row, its availability and server_time share one cutoff. Availability is computed by MySQL (G5).
     */
    private static final String SELECT = "SELECT e.id, e.name, e.capacity, e.status, e.created_by, e.created_at,"
            + " e.starts_at, e.venue, e.is_online, e.description, "
            + HELD + " AS held, " + BOOKED + " AS booked, e.capacity - " + HELD + " - " + BOOKED + " AS available,"
            + " UTC_TIMESTAMP(6) AS server_time FROM events e";

    /** Dated events soonest first, then undated events newest first. */
    private static final String ORDER = " ORDER BY e.starts_at IS NULL, e.starts_at ASC, e.created_at DESC, e.id DESC";

    private final JdbcTemplate jdbc;

    public EventController(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public record EventView(long id, String name, int capacity, long available, String status, Instant createdAt,
                            Instant startsAt, String venue, boolean online, String description) {
    }

    public record OrganiserEventView(EventView event, long held, long booked) {
    }

    public record CreateEventRequest(String name, Integer capacity, String startsAt, String venue,
                                     Boolean online, String description, Boolean publish) {
    }

    private record Row(EventView event, long createdBy, long held, long booked, Instant serverTime) {
    }

    private static final RowMapper<Row> ROW = (rs, i) -> new Row(
            new EventView(rs.getLong("id"), rs.getString("name"), rs.getInt("capacity"), rs.getLong("available"),
                    rs.getString("status"),
                    Times.utc(rs.getObject("created_at", LocalDateTime.class)),
                    Times.utc(rs.getObject("starts_at", LocalDateTime.class)),
                    rs.getString("venue"), rs.getBoolean("is_online"), rs.getString("description")),
            rs.getLong("created_by"), rs.getLong("held"), rs.getLong("booked"),
            Times.utc(rs.getObject("server_time", LocalDateTime.class)));

    @GetMapping("/api/events")
    public Map<String, Object> list() {
        List<Row> rows = jdbc.query(SELECT + " WHERE e.status = 'PUBLISHED'" + ORDER, ROW);
        return Map.of("events", rows.stream().map(Row::event).toList(), "serverTime", serverTime(rows));
    }

    /** A draft is visible only to the organiser who created it; to anyone else it does not exist. */
    @GetMapping("/api/events/{id}")
    public EventView get(@AuthenticationPrincipal AuthUser me, @PathVariable long id) {
        return find(id)
                .filter(r -> "PUBLISHED".equals(r.event().status()) || r.createdBy() == me.id())
                .map(Row::event)
                .orElseThrow(() -> ApiException.notFound("EVENT_NOT_FOUND", "Event not found."));
    }

    /** Organisers only (SecurityConfig). Own events including drafts, with the real breakdown. */
    @GetMapping("/api/organiser/events")
    public Map<String, Object> mine(@AuthenticationPrincipal AuthUser me) {
        List<Row> rows = jdbc.query(SELECT + " WHERE e.created_by = ?" + ORDER, ROW, me.id());
        return Map.of("events", rows.stream().map(r -> new OrganiserEventView(r.event(), r.held(), r.booked())).toList(),
                "serverTime", serverTime(rows));
    }

    /** Organisers only (SecurityConfig). New events are DRAFT unless publish is true. */
    @PostMapping("/api/events")
    public ResponseEntity<EventView> create(@AuthenticationPrincipal AuthUser me,
                                            @RequestBody CreateEventRequest req) {
        String name = req.name() == null ? "" : req.name().trim();
        if (name.isEmpty() || name.length() > 200) {
            throw ApiException.badRequest("INVALID_NAME", "Event name must be 1 to 200 characters.");
        }
        Integer capacity = req.capacity();
        if (capacity == null || capacity < 1 || capacity > MAX_CAPACITY) {
            throw ApiException.badRequest("INVALID_CAPACITY",
                    "Capacity must be a whole number from 1 to " + MAX_CAPACITY + ".");
        }
        LocalDateTime startsAt = null;
        if (req.startsAt() != null && !req.startsAt().isBlank()) {
            try {
                startsAt = LocalDateTime.ofInstant(Instant.parse(req.startsAt().trim()), ZoneOffset.UTC);
            } catch (DateTimeParseException e) {
                throw ApiException.badRequest("INVALID_START", "Start time must be an ISO-8601 UTC timestamp.");
            }
        }
        String venue = trimToNull(req.venue());
        if (venue != null && venue.length() > 200) {
            throw ApiException.badRequest("INVALID_VENUE", "Venue must be 200 characters or fewer.");
        }
        String description = trimToNull(req.description());
        if (description != null && description.length() > 2000) {
            throw ApiException.badRequest("INVALID_DESCRIPTION", "Description must be 2000 characters or fewer.");
        }
        boolean online = Boolean.TRUE.equals(req.online());
        boolean publish = Boolean.TRUE.equals(req.publish());
        final LocalDateTime start = startsAt;

        var keys = new GeneratedKeyHolder();
        jdbc.update(con -> {
            var ps = con.prepareStatement("""
                    INSERT INTO events (name, capacity, status, published_at, starts_at, venue, is_online,
                                        description, created_by, created_at)
                    VALUES (?, ?, ?, IF(?, UTC_TIMESTAMP(6), NULL), ?, ?, ?, ?, ?, UTC_TIMESTAMP(6))
                    """, java.sql.Statement.RETURN_GENERATED_KEYS);
            ps.setString(1, name);
            ps.setInt(2, capacity);
            ps.setString(3, publish ? "PUBLISHED" : "DRAFT");
            ps.setBoolean(4, publish);
            ps.setObject(5, start);
            ps.setString(6, venue);
            ps.setBoolean(7, online);
            ps.setString(8, description);
            ps.setLong(9, me.id());
            return ps;
        }, keys);
        long id = keys.getKey().longValue();
        return ResponseEntity.status(HttpStatus.CREATED).body(find(id).orElseThrow().event());
    }

    /** Organisers only (SecurityConfig), and only the event's creator. Repeat calls are harmless. */
    @PostMapping("/api/events/{id}/publish")
    public EventView publish(@AuthenticationPrincipal AuthUser me, @PathVariable long id) {
        Row row = find(id).filter(r -> r.createdBy() == me.id())
                .orElseThrow(() -> ApiException.notFound("EVENT_NOT_FOUND", "Event not found."));
        jdbc.update("UPDATE events SET status = 'PUBLISHED', published_at = UTC_TIMESTAMP(6)"
                + " WHERE id = ? AND status = 'DRAFT'", row.event().id());
        return find(id).orElseThrow().event();
    }

    private Optional<Row> find(long id) {
        return jdbc.query(SELECT + " WHERE e.id = ?", ROW, id).stream().findFirst();
    }

    private Instant serverTime(List<Row> rows) {
        return rows.isEmpty()
                ? Times.utc(jdbc.queryForObject("SELECT UTC_TIMESTAMP(6)", LocalDateTime.class))
                : rows.get(0).serverTime();
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
