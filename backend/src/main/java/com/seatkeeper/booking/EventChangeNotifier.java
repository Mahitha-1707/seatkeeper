package com.seatkeeper.booking;

import java.util.List;
import java.util.Objects;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Tells attendees when an event they booked changes. One notification row per attendee with a
 * confirmed booking for the event, written in the organiser's edit transaction, so an edit and its
 * notifications are committed together. The changes are stored as data (field, from, to) and
 * worded by the interface, which also shows times in the reader's own time zone.
 */
@Component
public class EventChangeNotifier {

    /** One changed field. Times are ISO-8601 UTC instants; null means "not set". */
    public record Change(String field, String from, String to) {
    }

    /** Longest text kept per value, so one notification always fits its column. */
    private static final int MAX_VALUE = 600;

    private final JdbcTemplate jdbc;
    private final ObjectMapper json;

    public EventChangeNotifier(JdbcTemplate jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    public static void diff(List<Change> out, String field, String before, String after) {
        if (!Objects.equals(before, after)) {
            out.add(new Change(field, clip(before), clip(after)));
        }
    }

    /** Returns how many attendees were notified; nothing is written when nothing changed. */
    public int notifyAttendees(long eventId, List<Change> changes) {
        if (changes.isEmpty()) {
            return 0;
        }
        String body;
        try {
            body = json.writeValueAsString(changes);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
        return jdbc.update("""
                INSERT INTO notifications (user_id, event_id, kind, changes, created_at)
                SELECT DISTINCT b.user_id, b.event_id, 'EVENT_UPDATED', ?, UTC_TIMESTAMP(6)
                FROM bookings b
                WHERE b.event_id = ? AND b.status = 'CONFIRMED'
                """, body, eventId);
    }

    private static String clip(String value) {
        if (value == null || value.length() <= MAX_VALUE) {
            return value;
        }
        return value.substring(0, MAX_VALUE - 3) + "...";
    }
}
