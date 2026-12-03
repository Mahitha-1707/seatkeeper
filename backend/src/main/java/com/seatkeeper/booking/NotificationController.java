package com.seatkeeper.booking;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.seatkeeper.auth.AuthUser;
import com.seatkeeper.common.Times;

/**
 * An attendee's notifications about events they booked (attendees only, see SecurityConfig).
 * Every query is scoped to user_id = the authenticated user, like My bookings (G4).
 */
@RestController
public class NotificationController {

    private static final int LIMIT = 50;

    private final JdbcTemplate jdbc;
    private final ObjectMapper json;

    public NotificationController(JdbcTemplate jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    public record NotificationView(long id, long eventId, String eventName, String kind, JsonNode changes,
                                   java.time.Instant createdAt, boolean read) {
    }

    @GetMapping("/api/me/notifications")
    public Map<String, Object> mine(@AuthenticationPrincipal AuthUser me) {
        List<NotificationView> items = jdbc.query("""
                SELECT n.id, n.event_id, e.name, n.kind, n.changes, n.created_at, n.read_at
                FROM notifications n JOIN events e ON e.id = n.event_id
                WHERE n.user_id = ?
                ORDER BY n.created_at DESC, n.id DESC
                LIMIT ?
                """, (rs, i) -> new NotificationView(rs.getLong("id"), rs.getLong("event_id"), rs.getString("name"),
                rs.getString("kind"), parse(rs.getString("changes")),
                Times.utc(rs.getObject("created_at", LocalDateTime.class)), rs.getObject("read_at") != null),
                me.id(), LIMIT);
        Long unread = jdbc.queryForObject("SELECT COUNT(*) FROM notifications WHERE user_id = ? AND read_at IS NULL",
                Long.class, me.id());
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("notifications", items);
        body.put("unread", unread == null ? 0 : unread);
        return body;
    }

    /** Marks every notification read. Repeat calls are harmless. */
    @PostMapping("/api/me/notifications/read")
    public Map<String, Object> readAll(@AuthenticationPrincipal AuthUser me) {
        int changed = jdbc.update("UPDATE notifications SET read_at = UTC_TIMESTAMP(6) WHERE user_id = ? AND read_at IS NULL",
                me.id());
        return Map.of("marked", changed, "unread", 0);
    }

    /** Marks one of the user's own notifications read; anyone else's id changes nothing. */
    @PostMapping("/api/me/notifications/{id}/read")
    public Map<String, Object> readOne(@AuthenticationPrincipal AuthUser me, @PathVariable long id) {
        int changed = jdbc.update(
                "UPDATE notifications SET read_at = UTC_TIMESTAMP(6) WHERE id = ? AND user_id = ? AND read_at IS NULL",
                id, me.id());
        Long unread = jdbc.queryForObject("SELECT COUNT(*) FROM notifications WHERE user_id = ? AND read_at IS NULL",
                Long.class, me.id());
        return Map.of("marked", changed, "unread", unread == null ? 0 : unread);
    }

    private JsonNode parse(String value) {
        try {
            return json.readTree(value);
        } catch (Exception e) {
            return json.createArrayNode();
        }
    }
}
