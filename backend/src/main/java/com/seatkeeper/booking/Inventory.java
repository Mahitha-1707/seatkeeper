package com.seatkeeper.booking;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * The SQL that every inventory decision is built on.
 * Callers must run these inside a READ COMMITTED transaction (see {@link BookingService}).
 */
@Component
public class Inventory {

    /**
     * G5: available = capacity - seats in unexpired HELD holds - seats in CONFIRMED bookings.
     * One statement, one cutoff (the ? parameter), and SUM(quantity) rather than COUNT(*).
     */
    static final String AVAILABLE_AT_CUTOFF = """
            SELECT e.capacity
                 - COALESCE((SELECT SUM(h.quantity) FROM holds h
                             WHERE h.event_id = e.id AND h.status = 'HELD' AND h.expires_at > ?), 0)
                 - COALESCE((SELECT SUM(b.quantity) FROM bookings b
                             WHERE b.event_id = e.id AND b.status = 'CONFIRMED'), 0) AS available
            FROM events e WHERE e.id = ?
            """;

    private final JdbcTemplate jdbc;

    public Inventory(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public record LockedEvent(long id, String name, int capacity) {
    }

    /**
     * G1: take an exclusive InnoDB row lock on the event. Competing hold, confirm and cancel
     * transactions for the same event (from any backend instance) queue here until commit/rollback.
     */
    public Optional<LockedEvent> lockEvent(long eventId) {
        List<LockedEvent> rows = jdbc.query("SELECT id, name, capacity FROM events WHERE id = ? FOR UPDATE",
                (rs, i) -> new LockedEvent(rs.getLong("id"), rs.getString("name"), rs.getInt("capacity")),
                eventId);
        return rows.stream().findFirst();
    }

    /**
     * G2: database time read in its own statement, called only AFTER the event lock is held,
     * so time spent waiting for the lock is counted against the hold.
     */
    public LocalDateTime dbNow() {
        return jdbc.queryForObject("SELECT UTC_TIMESTAMP(6)", LocalDateTime.class);
    }

    public long availableAt(long eventId, LocalDateTime cutoff) {
        Long value = jdbc.queryForObject(AVAILABLE_AT_CUTOFF, Long.class, cutoff, eventId);
        return value == null ? 0 : value;
    }
}
