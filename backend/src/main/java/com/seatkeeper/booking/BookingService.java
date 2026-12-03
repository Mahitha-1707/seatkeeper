package com.seatkeeper.booking;

import java.sql.Statement;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.seatkeeper.auth.AuthUser;
import com.seatkeeper.common.ApiException;
import com.seatkeeper.common.Times;

/**
 * Every inventory mutation runs in a Spring-managed READ COMMITTED transaction that
 * first locks the event row (SELECT ... FOR UPDATE), then reads the database time,
 * then re-reads the hold/booking state it acts on. The lock is held until commit/rollback.
 */
@Service
public class BookingService {

    private static final Pattern IDEMPOTENCY_KEY = Pattern.compile("^[A-Za-z0-9._:-]{8,100}$");

    private final JdbcTemplate jdbc;
    private final Inventory inventory;
    private final InventoryTransactions tx;
    private final ObjectMapper json;
    private final int holdTtlSeconds;
    private final int maxSeatsPerHold;
    private final int maxActiveHoldsPerEvent;
    private final EventPhase phases;

    public BookingService(JdbcTemplate jdbc, Inventory inventory, InventoryTransactions tx, EventPhase phases,
                          ObjectMapper json, @Value("${app.hold-ttl-seconds:120}") int holdTtlSeconds,
                          @Value("${app.limits.max-seats-per-hold:10}") int maxSeatsPerHold,
                          @Value("${app.limits.max-active-holds-per-user-per-event:1}") int maxActiveHoldsPerEvent) {
        this.jdbc = jdbc;
        this.inventory = inventory;
        this.json = json;
        this.holdTtlSeconds = holdTtlSeconds;
        this.maxSeatsPerHold = maxSeatsPerHold;
        this.maxActiveHoldsPerEvent = maxActiveHoldsPerEvent;
        this.tx = tx;
        this.phases = phases;
    }

    // ------------------------------------------------------------------ rows

    record HoldRow(long id, long eventId, long userId, int quantity, String status,
                   LocalDateTime createdAt, LocalDateTime expiresAt) {
    }

    record BookingRow(long id, long holdId, long eventId, long userId, int quantity, String status,
                      LocalDateTime createdAt, LocalDateTime cancelledAt, LocalDateTime checkedInAt) {
    }

    record StoredConfirmation(long holdId, String requestHash, int status, String body) {
    }

    /** Idempotency records are scoped to (user, operation, key). */
    static final String OP_CONFIRM_HOLD = "CONFIRM_HOLD";

    /**
     * Fingerprint of a confirm request. The request has no body; it is fully identified by the
     * operation and the hold id in the path, so that is what is hashed.
     */
    static String confirmFingerprint(long holdId) {
        return com.seatkeeper.auth.Tokens.hash(OP_CONFIRM_HOLD + ":" + holdId);
    }

    /** Result of a confirm call: the exact HTTP status and JSON body to send. */
    public record ConfirmResult(int status, String body, boolean replayed) {
    }

    public record HoldView(long id, long eventId, String eventName, int quantity, String status,
                           Instant createdAt, Instant expiresAt, Instant serverTime) {
    }

    public record CancelResult(String type, long id, String status, int seatsReleased, long available) {
    }

    // ------------------------------------------------------------------ hold

    public HoldView createHold(AuthUser me, long eventId, Integer quantity) {
        if (quantity == null || quantity < 1) {
            throw ApiException.badRequest("INVALID_QUANTITY", "Choose at least 1 seat.");
        }
        return tx.run(() -> {
            Inventory.LockedEvent event = inventory.lockEvent(eventId)
                    .filter(Inventory.LockedEvent::published)
                    .orElseThrow(() -> ApiException.notFound("EVENT_NOT_FOUND", "Event not found."));
            // N, the most one request may take: the event capacity, capped by the system limit.
            int maxPerHold = Math.min(event.capacity(), maxSeatsPerHold);
            if (quantity > maxPerHold) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_QUANTITY",
                        "You can hold up to " + maxPerHold + (maxPerHold == 1 ? " seat" : " seats") + " at a time.",
                        Map.of("maxPerHold", maxPerHold));
            }
            LocalDateTime now = inventory.dbNow();
            if (event.bookingClosedAt(now)) {
                throw bookingClosed(event);
            }
            // Fairness limit, checked under the event lock so duplicate clicks cannot both pass.
            if (inventory.activeHoldsFor(eventId, me.id(), now) >= maxActiveHoldsPerEvent) {
                throw ApiException.conflict("ACTIVE_HOLD_EXISTS",
                        "You already have an active hold for this event. Confirm or cancel it first.");
            }
            // A hold never outlives the booking window: close to the start it is cut short, so the
            // countdown the attendee sees ends when booking closes, not after it.
            LocalDateTime expiresAt = now.plusSeconds(holdTtlSeconds);
            if (event.startsAt() != null && expiresAt.isAfter(event.startsAt())) {
                expiresAt = event.startsAt();
            }
            final LocalDateTime holdExpiresAt = expiresAt;
            // The capacity decision is made by MySQL, not by Java: the row is inserted only if
            // capacity - unexpired held seats - confirmed seats >= quantity, evaluated in the same
            // statement that inserts it. The event row lock above serializes competing inserts.
            var keys = new GeneratedKeyHolder();
            int inserted = jdbc.update(con -> {
                var ps = con.prepareStatement("""
                        INSERT INTO holds (event_id, user_id, quantity, status, created_at, expires_at)
                        SELECT e.id, ?, ?, 'HELD', ?, ?
                        FROM events e
                        WHERE e.id = ?
                          AND e.capacity
                              - COALESCE((SELECT SUM(h.quantity) FROM holds h
                                          WHERE h.event_id = e.id AND h.status = 'HELD' AND h.expires_at > ?), 0)
                              - COALESCE((SELECT SUM(b.quantity) FROM bookings b
                                          WHERE b.event_id = e.id AND b.status = 'CONFIRMED'), 0)
                              >= ?
                        """, Statement.RETURN_GENERATED_KEYS);
                ps.setLong(1, me.id());
                ps.setInt(2, quantity);
                ps.setObject(3, now);
                ps.setObject(4, holdExpiresAt);
                ps.setLong(5, eventId);
                ps.setObject(6, now);
                ps.setInt(7, quantity);
                return ps;
            }, keys);
            if (inserted == 0) {
                // Rejected by the database. Read what is left only to explain the refusal.
                long available = inventory.availableAt(eventId, now);
                String code = available == 0 ? "SOLD_OUT" : "NOT_ENOUGH_SEATS";
                String message = available == 0
                        ? "Sold out. No seats are available for this event right now."
                        : "Only " + available + (available == 1 ? " seat is" : " seats are")
                                + " available. Choose " + available + " or fewer.";
                throw new ApiException(HttpStatus.CONFLICT, code, message, Map.of("available", available));
            }
            return new HoldView(keys.getKey().longValue(), eventId, event.name(), quantity, "HELD",
                    Times.utc(now), Times.utc(holdExpiresAt), Times.utc(now));
        });
    }

    private static ApiException bookingClosed(Inventory.LockedEvent event) {
        if (event.closedByOrganiser() != null) {
            return new ApiException(HttpStatus.CONFLICT, "BOOKING_CLOSED",
                    "The organiser has closed booking for this event.",
                    Map.of("reason", "ORGANISER"));
        }
        return new ApiException(HttpStatus.CONFLICT, "BOOKING_CLOSED",
                "Booking for this event closed when it started.",
                Map.of("reason", "STARTED", "startsAt", Times.utc(event.startsAt())));
    }

    // ------------------------------------------------------------------ confirm

    public ConfirmResult confirm(AuthUser me, long holdId, String idempotencyKey) {
        if (idempotencyKey == null || !IDEMPOTENCY_KEY.matcher(idempotencyKey).matches()) {
            throw ApiException.badRequest("INVALID_IDEMPOTENCY_KEY",
                    "Idempotency-Key must be 8 to 100 characters: letters, digits, '.', '_', ':' or '-'.");
        }
        try {
            return tx.run(() -> confirmInTransaction(me, holdId, idempotencyKey));
        } catch (DuplicateKeyException race) {
            // A concurrent request committed first and this transaction has been rolled back.
            // Resolve from the committed record in a fresh transaction.
            return tx.run(() -> {
                Optional<StoredConfirmation> stored = findConfirmation(me.id(), idempotencyKey);
                if (stored.isPresent()) {
                    return replayOrReject(stored.get(), holdId);
                }
                // The conflict was on bookings.hold_id: report the hold's current state.
                return confirmInTransaction(me, holdId, idempotencyKey);
            });
        }
    }

    private ConfirmResult confirmInTransaction(AuthUser me, long holdId, String key) {
        // 1. Ownership. Another user's hold looks exactly like a missing one.
        HoldRow initial = findHold(holdId, false)
                .filter(h -> h.userId() == me.id())
                .orElseThrow(() -> ApiException.notFound("HOLD_NOT_FOUND", "Hold not found."));

        // 2. Replay check before any lifecycle check (G3).
        Optional<StoredConfirmation> stored = findConfirmation(me.id(), key);
        if (stored.isPresent()) {
            return replayOrReject(stored.get(), holdId);
        }

        // 3. Lock the event row (G1). A hold never changes event, so initial.eventId() is safe.
        Inventory.LockedEvent event = inventory.lockEvent(initial.eventId()).orElseThrow();

        // 4. Re-read state after the lock. A same-key request may have committed while we waited.
        stored = findConfirmation(me.id(), key);
        if (stored.isPresent()) {
            return replayOrReject(stored.get(), holdId);
        }
        HoldRow hold = findHold(holdId, true).orElseThrow();
        LocalDateTime now = inventory.dbNow(); // G2: separate statement, after the lock.

        switch (hold.status()) {
            case "CONFIRMED" -> throw ApiException.conflict("HOLD_ALREADY_CONFIRMED",
                    "This hold has already been confirmed.");
            case "CANCELLED" -> throw ApiException.conflict("HOLD_CANCELLED",
                    "This hold was cancelled. Hold seats again to book.");
            case "EXPIRED" -> throw new ApiException(HttpStatus.CONFLICT, "HOLD_EXPIRED",
                    "This hold expired and its seats were released. Hold seats again to book.",
                    Map.of("expiredAt", Times.utc(hold.expiresAt())));
            default -> {
                if (!hold.expiresAt().isAfter(now)) {
                    throw new ApiException(HttpStatus.CONFLICT, "HOLD_EXPIRED",
                            "This hold expired and its seats were released. Hold seats again to book.",
                            Map.of("expiredAt", Times.utc(hold.expiresAt())));
                }
                // Defence in depth: holds made by an older release may run past the start.
                if (event.bookingClosedAt(now)) {
                    throw bookingClosed(event);
                }
            }
        }

        // 5. Convert hold -> booking atomically (same transaction).
        int changed = jdbc.update(
                "UPDATE holds SET status = 'CONFIRMED', updated_at = ? WHERE id = ? AND status = 'HELD' AND expires_at > ?",
                now, holdId, now);
        if (changed != 1) {
            throw new IllegalStateException("Hold " + holdId + " changed while the event lock was held");
        }
        var keys = new GeneratedKeyHolder();
        jdbc.update(con -> {
            var ps = con.prepareStatement("""
                    INSERT INTO bookings (hold_id, event_id, user_id, quantity, status, created_at)
                    VALUES (?, ?, ?, ?, 'CONFIRMED', ?)
                    """, Statement.RETURN_GENERATED_KEYS);
            ps.setLong(1, holdId);
            ps.setLong(2, hold.eventId());
            ps.setLong(3, me.id());
            ps.setInt(4, hold.quantity());
            ps.setObject(5, now);
            return ps;
        }, keys);
        long bookingId = keys.getKey().longValue();

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("bookingId", bookingId);
        body.put("holdId", holdId);
        body.put("eventId", hold.eventId());
        body.put("eventName", event.name());
        body.put("quantity", hold.quantity());
        body.put("status", "CONFIRMED");
        body.put("createdAt", Times.utc(now).toString());
        String responseBody = toJson(body);

        // 6. Persist the successful response under (user_id, operation, idempotency_key) with its fingerprint.
        jdbc.update("""
                INSERT INTO confirmations (user_id, idempotency_key, operation, request_hash, hold_id, booking_id,
                                           response_status, response_body, created_at)
                VALUES (?, ?, ?, ?, ?, ?, 201, ?, ?)
                """, me.id(), key, OP_CONFIRM_HOLD, confirmFingerprint(holdId), holdId, bookingId, responseBody, now);
        return new ConfirmResult(201, responseBody, false);
    }

    private ConfirmResult replayOrReject(StoredConfirmation stored, long holdId) {
        // A NULL fingerprint was written by the previous release (see V6); its request was the hold id.
        boolean sameRequest = stored.requestHash() == null
                ? stored.holdId() == holdId
                : stored.requestHash().equals(confirmFingerprint(holdId));
        if (!sameRequest) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "IDEMPOTENCY_KEY_REUSED",
                    "This Idempotency-Key was already used for a different request.");
        }
        return new ConfirmResult(stored.status(), stored.body(), true);
    }

    // ------------------------------------------------------------------ cancel

    public CancelResult cancelHold(AuthUser me, long holdId) {
        return tx.run(() -> {
            HoldRow initial = findHold(holdId, false)
                    .filter(h -> h.userId() == me.id())
                    .orElseThrow(() -> ApiException.notFound("HOLD_NOT_FOUND", "Hold not found."));
            inventory.lockEvent(initial.eventId()).orElseThrow();
            HoldRow hold = findHold(holdId, true).orElseThrow();
            LocalDateTime now = inventory.dbNow();

            int released = 0;
            String effective;
            switch (hold.status()) {
                case "CONFIRMED" -> throw ApiException.conflict("HOLD_ALREADY_CONFIRMED",
                        "This hold is now a booking. Cancel the booking instead.");
                case "CANCELLED" -> effective = "CANCELLED"; // repeat: nothing to release
                case "EXPIRED" -> effective = "EXPIRED"; // already released by expiry
                default -> {
                    if (hold.expiresAt().isAfter(now)) {
                        // Guarded UPDATE: releases seats at most once.
                        int changed = jdbc.update(
                                "UPDATE holds SET status = 'CANCELLED', updated_at = ? WHERE id = ? AND status = 'HELD'",
                                now, holdId);
                        released = changed == 1 ? hold.quantity() : 0;
                        effective = "CANCELLED";
                    } else {
                        effective = "EXPIRED"; // its seats were already released by expiry
                    }
                }
            }
            return new CancelResult("hold", holdId, effective, released, inventory.availableAt(hold.eventId(), now));
        });
    }

    public CancelResult cancelBooking(AuthUser me, long bookingId) {
        return tx.run(() -> {
            BookingRow initial = findBooking(bookingId, false)
                    .filter(b -> b.userId() == me.id())
                    .orElseThrow(() -> ApiException.notFound("BOOKING_NOT_FOUND", "Booking not found."));
            inventory.lockEvent(initial.eventId()).orElseThrow();
            BookingRow booking = findBooking(bookingId, true).orElseThrow();
            LocalDateTime now = inventory.dbNow();

            if ("CONFIRMED".equals(booking.status()) && booking.checkedInAt() != null) {
                // The seats were used at the door; cancelling now would put them back on sale.
                throw new ApiException(HttpStatus.CONFLICT, "BOOKING_USED",
                        "This ticket was already used at the entrance, so the booking cannot be cancelled.",
                        Map.of("checkedInAt", Times.utc(booking.checkedInAt())));
            }
            int released = 0;
            if ("CONFIRMED".equals(booking.status())) {
                int changed = jdbc.update(
                        "UPDATE bookings SET status = 'CANCELLED', cancelled_at = ? WHERE id = ? AND status = 'CONFIRMED'",
                        now, bookingId);
                released = changed == 1 ? booking.quantity() : 0;
            }
            return new CancelResult("booking", bookingId, "CANCELLED", released,
                    inventory.availableAt(booking.eventId(), now));
        });
    }

    // ------------------------------------------------------------------ my bookings

    /** Only rows where user_id = the authenticated user (G4). One statement per list, one cutoff each. */
    public Map<String, Object> myBookings(AuthUser me) {
        LocalDateTime now = jdbc.queryForObject("SELECT UTC_TIMESTAMP(6)", LocalDateTime.class);
        List<HoldView> holds = jdbc.query("""
                SELECT h.id, h.event_id, e.name, h.quantity, h.created_at, h.expires_at,
                       CASE WHEN h.status = 'HELD' AND h.expires_at <= ? THEN 'EXPIRED' ELSE h.status END AS effective
                FROM holds h JOIN events e ON e.id = h.event_id
                WHERE h.user_id = ? AND h.status <> 'CONFIRMED'
                ORDER BY h.created_at DESC, h.id DESC
                LIMIT 100
                """,
                (rs, i) -> new HoldView(rs.getLong("id"), rs.getLong("event_id"), rs.getString("name"),
                        rs.getInt("quantity"), rs.getString("effective"),
                        Times.utc(rs.getObject("created_at", LocalDateTime.class)),
                        Times.utc(rs.getObject("expires_at", LocalDateTime.class)), Times.utc(now)),
                now, me.id());
        List<Map<String, Object>> bookings = jdbc.query("""
                SELECT b.id, b.hold_id, b.event_id, e.name, e.starts_at, b.quantity, b.status, b.created_at, b.cancelled_at,
                       b.checked_in_at
                FROM bookings b JOIN events e ON e.id = b.event_id
                WHERE b.user_id = ?
                ORDER BY b.created_at DESC, b.id DESC
                LIMIT 100
                """,
                (rs, i) -> {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("id", rs.getLong("id"));
                    m.put("holdId", rs.getLong("hold_id"));
                    m.put("eventId", rs.getLong("event_id"));
                    m.put("eventName", rs.getString("name"));
                    // null when the organiser has not set a date; the UI shows "Date to be announced".
                    m.put("startsAt", Times.utc(rs.getObject("starts_at", LocalDateTime.class)));
                    m.put("quantity", rs.getInt("quantity"));
                    m.put("status", rs.getString("status"));
                    m.put("createdAt", Times.utc(rs.getObject("created_at", LocalDateTime.class)));
                    Instant cancelledAt = Times.utc(rs.getObject("cancelled_at", LocalDateTime.class));
                    if (cancelledAt != null) {
                        m.put("cancelledAt", cancelledAt);
                    }
                    Instant checkedInAt = Times.utc(rs.getObject("checked_in_at", LocalDateTime.class));
                    if (checkedInAt != null) {
                        m.put("checkedInAt", checkedInAt);
                    }
                    return m;
                },
                me.id());
        // Display details for every event above, keyed by event id, so the interface can draw each
        // ticket with its event's poster, date and place. Same user filter as the lists (G4).
        Map<String, Object> events = new LinkedHashMap<>();
        jdbc.query("SELECT e.id, e.category, e.price, e.starts_at, e.ends_at, e.venue, e.is_online, " + phases.sql("e") + " AS phase"
                + " FROM events e WHERE e.id IN (SELECT event_id FROM holds WHERE user_id = ?"
                + " UNION SELECT event_id FROM bookings WHERE user_id = ?)",
                rs -> {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("category", rs.getString("category"));
                    m.put("startsAt", Times.utc(rs.getObject("starts_at", LocalDateTime.class)));
                    m.put("venue", rs.getString("venue"));
                    m.put("online", rs.getBoolean("is_online"));
                    m.put("price", rs.getInt("price"));
                    Instant endsAt = Times.utc(rs.getObject("ends_at", LocalDateTime.class));
                    if (endsAt != null) {
                        m.put("endsAt", endsAt);
                    }
                    // UPCOMING, ONGOING or COMPLETED, from the event's real times (see EventPhase).
                    m.put("phase", rs.getString("phase"));
                    events.put(String.valueOf(rs.getLong("id")), m);
                },
                me.id(), me.id());
        return Map.of("holds", holds, "bookings", bookings, "events", events, "serverTime", Times.utc(now));
    }

    // ------------------------------------------------------------------ queries

    private Optional<HoldRow> findHold(long id, boolean forUpdate) {
        String sql = "SELECT id, event_id, user_id, quantity, status, created_at, expires_at FROM holds WHERE id = ?"
                + (forUpdate ? " FOR UPDATE" : "");
        return jdbc.query(sql, (rs, i) -> new HoldRow(rs.getLong("id"), rs.getLong("event_id"),
                rs.getLong("user_id"), rs.getInt("quantity"), rs.getString("status"),
                rs.getObject("created_at", LocalDateTime.class), rs.getObject("expires_at", LocalDateTime.class)), id)
                .stream().findFirst();
    }

    private Optional<BookingRow> findBooking(long id, boolean forUpdate) {
        String sql = "SELECT id, hold_id, event_id, user_id, quantity, status, created_at, cancelled_at, checked_in_at"
                + " FROM bookings WHERE id = ?" + (forUpdate ? " FOR UPDATE" : "");
        return jdbc.query(sql, (rs, i) -> new BookingRow(rs.getLong("id"), rs.getLong("hold_id"),
                rs.getLong("event_id"), rs.getLong("user_id"), rs.getInt("quantity"), rs.getString("status"),
                rs.getObject("created_at", LocalDateTime.class), rs.getObject("cancelled_at", LocalDateTime.class),
                rs.getObject("checked_in_at", LocalDateTime.class)), id)
                .stream().findFirst();
    }

    private Optional<StoredConfirmation> findConfirmation(long userId, String key) {
        return jdbc.query(
                """
                SELECT hold_id, request_hash, response_status, response_body FROM confirmations
                WHERE user_id = ? AND operation = ? AND idempotency_key = ?
                """,
                (rs, i) -> new StoredConfirmation(rs.getLong("hold_id"), rs.getString("request_hash"),
                        rs.getInt("response_status"), rs.getString("response_body")),
                userId, OP_CONFIRM_HOLD, key).stream().findFirst();
    }

    private String toJson(Object value) {
        try {
            return json.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }
}
