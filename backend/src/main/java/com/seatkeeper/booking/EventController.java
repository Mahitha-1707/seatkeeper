package com.seatkeeper.booking;

import java.time.Instant;
import java.util.List;
import java.util.Map;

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
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.seatkeeper.auth.AuthUser;
import com.seatkeeper.common.ApiException;
import com.seatkeeper.common.Times;

@RestController
@RequestMapping("/api/events")
public class EventController {

    public static final int MAX_CAPACITY = 100_000;

    /**
     * Event list with live availability. One statement: UTC_TIMESTAMP(6) is evaluated once per
     * statement in MySQL, so every row and server_time share the same cutoff.
     */
    private static final String LIST_SQL = """
            SELECT e.id, e.name, e.capacity, e.created_at,
                   e.capacity
                     - COALESCE((SELECT SUM(h.quantity) FROM holds h
                                 WHERE h.event_id = e.id AND h.status = 'HELD'
                                   AND h.expires_at > UTC_TIMESTAMP(6)), 0)
                     - COALESCE((SELECT SUM(b.quantity) FROM bookings b
                                 WHERE b.event_id = e.id AND b.status = 'CONFIRMED'), 0) AS available,
                   UTC_TIMESTAMP(6) AS server_time
            FROM events e
            """;

    private final JdbcTemplate jdbc;

    public EventController(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public record EventView(long id, String name, int capacity, long available, Instant createdAt) {
    }

    public record CreateEventRequest(String name, Integer capacity) {
    }

    private record Row(EventView event, Instant serverTime) {
    }

    private static final RowMapper<Row> ROW = (rs, i) -> new Row(
            new EventView(rs.getLong("id"), rs.getString("name"), rs.getInt("capacity"), rs.getLong("available"),
                    Times.utc(rs.getObject("created_at", java.time.LocalDateTime.class))),
            Times.utc(rs.getObject("server_time", java.time.LocalDateTime.class)));

    @GetMapping
    public Map<String, Object> list() {
        List<Row> rows = jdbc.query(LIST_SQL + " ORDER BY e.created_at DESC, e.id DESC", ROW);
        Instant serverTime = rows.isEmpty()
                ? Times.utc(jdbc.queryForObject("SELECT UTC_TIMESTAMP(6)", java.time.LocalDateTime.class))
                : rows.get(0).serverTime();
        return Map.of("events", rows.stream().map(Row::event).toList(), "serverTime", serverTime);
    }

    @GetMapping("/{id}")
    public EventView get(@PathVariable long id) {
        return jdbc.query(LIST_SQL + " WHERE e.id = ?", ROW, id).stream().findFirst()
                .map(Row::event)
                .orElseThrow(() -> ApiException.notFound("EVENT_NOT_FOUND", "Event not found."));
    }

    /** Organisers only (enforced in SecurityConfig). Capacity is fixed: there is no update endpoint. */
    @PostMapping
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
        var keys = new GeneratedKeyHolder();
        jdbc.update(con -> {
            var ps = con.prepareStatement(
                    "INSERT INTO events (name, capacity, created_by, created_at) VALUES (?, ?, ?, UTC_TIMESTAMP(6))",
                    java.sql.Statement.RETURN_GENERATED_KEYS);
            ps.setString(1, name);
            ps.setInt(2, capacity);
            ps.setLong(3, me.id());
            return ps;
        }, keys);
        long id = keys.getKey().longValue();
        return ResponseEntity.status(HttpStatus.CREATED).body(get(id));
    }
}
