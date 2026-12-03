package com.seatkeeper.booking;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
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

    /** Optional; it only picks the poster the interface draws. Matches ck_events_category (V9). */
    public static final List<String> CATEGORIES = List.of("WORKSHOP", "CODING", "CONCERT", "TALK", "FILM");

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
    private static final String SELECT_TEMPLATE = "SELECT e.id, e.name, e.capacity, e.price, e.status, e.created_by, e.created_at,"
            + " e.starts_at, e.ends_at, e.venue, e.is_online, e.description, e.category,"
            + " e.booking_closed_at, e.contact_email, e.contact_phone, e.updated_at, __PHASE__ AS phase, "
            + HELD + " AS held, " + BOOKED + " AS booked, e.capacity - " + HELD + " - " + BOOKED + " AS available,"
            + " UTC_TIMESTAMP(6) AS server_time FROM events e";

    /** Dated events soonest first, then undated events newest first. */
    private static final String ORDER = " ORDER BY e.starts_at IS NULL, e.starts_at ASC, e.created_at DESC, e.id DESC";

    private final JdbcTemplate jdbc;
    private final InventoryTransactions tx;
    private final EventChangeNotifier notifier;
    private final EventPhase phases;
    /** SELECT_TEMPLATE with the phase expression filled in (it depends on the configured time zone). */
    private final String select;

    public EventController(JdbcTemplate jdbc, InventoryTransactions tx, EventChangeNotifier notifier,
                           EventPhase phases) {
        this.jdbc = jdbc;
        this.tx = tx;
        this.notifier = notifier;
        this.phases = phases;
        this.select = SELECT_TEMPLATE.replace("__PHASE__", phases.sql("e"));
    }

    public record EventView(long id, String name, int capacity, long available, String status, Instant createdAt,
                            Instant startsAt, String venue, boolean online, String description,
                            String category, Instant endsAt, Instant bookingClosedAt, String contactEmail,
                            String contactPhone, Instant updatedAt, String phase, int price) {
    }

    public record OrganiserEventView(EventView event, long held, long booked) {
    }

    public record CreateEventRequest(String name, Integer capacity, String startsAt, String venue,
                                     Boolean online, String description, Boolean publish,
                                     String category, String endsAt, String contactEmail, String contactPhone,
                                     Integer price) {
    }

    /**
     * The organiser's edit: every editable field, as the form shows it. Capacity is not editable.
     * A missing price leaves the current one.
     */
    public record UpdateEventRequest(String name, String startsAt, String endsAt, String venue, Boolean online,
                                     String description, String category, String contactEmail,
                                     String contactPhone, Integer price) {
    }

    /** Validated, normalised event details shared by create and edit. */
    private record Fields(String name, LocalDateTime startsAt, LocalDateTime endsAt, String venue, boolean online,
                          String description, String category, String contactEmail, String contactPhone) {
    }

    /** Whole rupees per seat, paid at the venue. 0 is a free event. */
    public static final int MAX_PRICE = 100_000;

    private static void checkPrice(Integer price) {
        if (price != null && (price < 0 || price > MAX_PRICE)) {
            throw ApiException.badRequest("INVALID_PRICE",
                    "Price must be a whole number of rupees from 0 (free) to " + MAX_PRICE + ".");
        }
    }

    private record Row(EventView event, long createdBy, long held, long booked, Instant serverTime) {
    }

    private static final RowMapper<Row> ROW = (rs, i) -> new Row(
            new EventView(rs.getLong("id"), rs.getString("name"), rs.getInt("capacity"), rs.getLong("available"),
                    rs.getString("status"),
                    Times.utc(rs.getObject("created_at", LocalDateTime.class)),
                    Times.utc(rs.getObject("starts_at", LocalDateTime.class)),
                    rs.getString("venue"), rs.getBoolean("is_online"), rs.getString("description"),
                    rs.getString("category"),
                    Times.utc(rs.getObject("ends_at", LocalDateTime.class)),
                    Times.utc(rs.getObject("booking_closed_at", LocalDateTime.class)),
                    rs.getString("contact_email"), rs.getString("contact_phone"),
                    Times.utc(rs.getObject("updated_at", LocalDateTime.class)), rs.getString("phase"),
                    rs.getInt("price")),
            rs.getLong("created_by"), rs.getLong("held"), rs.getLong("booked"),
            Times.utc(rs.getObject("server_time", LocalDateTime.class)));

    public static final int DEFAULT_PAGE_SIZE = 10;
    public static final int MAX_PAGE_SIZE = 50;

    /**
     * Published events, with optional search and date filters, paginated.
     * q: case-insensitive match on name or venue. from/to: ISO-8601 instants bounding starts_at
     * (an event with no date is excluded when either bound is given). page is 0-based.
     */
    @GetMapping("/api/events")
    public Map<String, Object> list(@RequestParam(required = false) String q,
                                    @RequestParam(required = false) String from,
                                    @RequestParam(required = false) String to,
                                    @RequestParam(required = false) String phase,
                                    @RequestParam(defaultValue = "0") int page,
                                    @RequestParam(defaultValue = "" + DEFAULT_PAGE_SIZE) int size) {
        String wanted = trimToNull(phase);
        if (wanted != null && !EventPhase.ALL.contains(wanted)) {
            throw ApiException.badRequest("INVALID_PHASE", "phase must be UPCOMING, ONGOING or COMPLETED.");
        }
        if (page < 0 || size < 1 || size > MAX_PAGE_SIZE) {
            throw ApiException.badRequest("INVALID_PAGE", "page must be 0 or more and size 1 to " + MAX_PAGE_SIZE + ".");
        }
        StringBuilder where = new StringBuilder(" WHERE e.status = 'PUBLISHED'");
        List<Object> args = new ArrayList<>();
        String query = trimToNull(q);
        if (query != null) {
            if (query.length() > 100) {
                throw ApiException.badRequest("INVALID_QUERY", "Search text must be 100 characters or fewer.");
            }
            String like = "%" + query.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
            where.append(" AND (e.name LIKE ? OR e.venue LIKE ?)");
            args.add(like);
            args.add(like);
        }
        LocalDateTime fromTime = parseInstantParam(from, "from");
        LocalDateTime toTime = parseInstantParam(to, "to");
        if (fromTime != null) {
            where.append(" AND e.starts_at >= ?");
            args.add(fromTime);
        }
        if (toTime != null) {
            where.append(" AND e.starts_at < ?");
            args.add(toTime);
        }
        // Counts for each phase under the same search and dates, for the tabs (one statement, one clock).
        Map<String, Long> counts = new LinkedHashMap<>();
        EventPhase.ALL.forEach(p -> counts.put(p, 0L));
        jdbc.query("SELECT " + phases.sql("e") + " AS phase, COUNT(*) AS n FROM events e" + where + " GROUP BY phase",
                rs -> { counts.put(rs.getString("phase"), rs.getLong("n")); }, args.toArray());
        String order = ORDER;
        if (wanted != null) {
            where.append(" AND ").append(phases.sql("e")).append(" = ?");
            args.add(wanted);
            if (EventPhase.COMPLETED.equals(wanted)) {
                // Most recently finished first.
                order = " ORDER BY " + phases.effectiveEnd("e") + " DESC, e.id DESC";
            }
        }
        Long total = jdbc.queryForObject("SELECT COUNT(*) FROM events e" + where, Long.class, args.toArray());
        List<Object> pageArgs = new ArrayList<>(args);
        pageArgs.add(size);
        pageArgs.add((long) page * size);
        List<Row> rows = jdbc.query(select + where + order + " LIMIT ? OFFSET ?", ROW, pageArgs.toArray());
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("events", rows.stream().map(Row::event).toList());
        body.put("page", page);
        body.put("size", size);
        body.put("total", total == null ? 0 : total);
        body.put("phaseCounts", counts);
        body.put("serverTime", serverTime(rows));
        return body;
    }

    private static LocalDateTime parseInstantParam(String value, String name) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return LocalDateTime.ofInstant(Instant.parse(value.trim()), ZoneOffset.UTC);
        } catch (DateTimeParseException e) {
            throw ApiException.badRequest("INVALID_DATE", name + " must be an ISO-8601 UTC timestamp.");
        }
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
        List<Row> rows = jdbc.query(select + " WHERE e.created_by = ?" + ORDER, ROW, me.id());
        return Map.of("events", rows.stream().map(r -> new OrganiserEventView(r.event(), r.held(), r.booked())).toList(),
                "serverTime", serverTime(rows));
    }

    /** Organisers only (SecurityConfig). New events are DRAFT unless publish is true. */
    @PostMapping("/api/events")
    public ResponseEntity<EventView> create(@AuthenticationPrincipal AuthUser me,
                                            @RequestBody CreateEventRequest req) {
        Integer capacity = req.capacity();
        if (capacity == null || capacity < 1 || capacity > MAX_CAPACITY) {
            throw ApiException.badRequest("INVALID_CAPACITY",
                    "Capacity must be a whole number from 1 to " + MAX_CAPACITY + ".");
        }
        Fields f = validate(req.name(), req.startsAt(), req.endsAt(), req.venue(), req.online(), req.description(),
                req.category(), req.contactEmail(), req.contactPhone());
        checkPrice(req.price());
        int price = req.price() == null ? 0 : req.price();
        boolean publish = Boolean.TRUE.equals(req.publish());

        var keys = new GeneratedKeyHolder();
        jdbc.update(con -> {
            var ps = con.prepareStatement("""
                    INSERT INTO events (name, capacity, status, published_at, starts_at, venue, is_online,
                                        description, category, created_by, created_at, ends_at,
                                        contact_email, contact_phone, price)
                    VALUES (?, ?, ?, IF(?, UTC_TIMESTAMP(6), NULL), ?, ?, ?, ?, ?, ?, UTC_TIMESTAMP(6), ?, ?, ?, ?)
                    """, java.sql.Statement.RETURN_GENERATED_KEYS);
            ps.setString(1, f.name());
            ps.setInt(2, capacity);
            ps.setString(3, publish ? "PUBLISHED" : "DRAFT");
            ps.setBoolean(4, publish);
            ps.setObject(5, f.startsAt());
            ps.setString(6, f.venue());
            ps.setBoolean(7, f.online());
            ps.setString(8, f.description());
            ps.setString(9, f.category());
            ps.setLong(10, me.id());
            ps.setObject(11, f.endsAt());
            ps.setString(12, f.contactEmail());
            ps.setString(13, f.contactPhone());
            ps.setInt(14, price);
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

    /**
     * Organisers only (SecurityConfig), and only the event's creator. Replaces the editable details
     * (not capacity) and, when something an attendee relies on changed, notifies everyone holding a
     * confirmed booking. The event row is locked so the edit and its notifications are one change.
     */
    @PutMapping("/api/events/{id}")
    public Map<String, Object> update(@AuthenticationPrincipal AuthUser me, @PathVariable long id,
                                      @RequestBody UpdateEventRequest req) {
        Fields f = validate(req.name(), req.startsAt(), req.endsAt(), req.venue(), req.online(), req.description(),
                req.category(), req.contactEmail(), req.contactPhone());
        checkPrice(req.price());
        int notified = tx.run(() -> {
            Fields before = jdbc.query("""
                    SELECT name, starts_at, ends_at, venue, is_online, description, category, contact_email, contact_phone
                    FROM events WHERE id = ? AND created_by = ? FOR UPDATE
                    """, (rs, i) -> new Fields(rs.getString("name"),
                            rs.getObject("starts_at", LocalDateTime.class), rs.getObject("ends_at", LocalDateTime.class),
                            rs.getString("venue"), rs.getBoolean("is_online"), rs.getString("description"),
                            rs.getString("category"), rs.getString("contact_email"), rs.getString("contact_phone")),
                    id, me.id()).stream().findFirst()
                    .orElseThrow(() -> ApiException.notFound("EVENT_NOT_FOUND", "Event not found."));
            int oldPrice = jdbc.queryForObject("SELECT price FROM events WHERE id = ?", Integer.class, id);
            int newPrice = req.price() == null ? oldPrice : req.price();
            jdbc.update("""
                    UPDATE events SET price = ?, name = ?, starts_at = ?, ends_at = ?, venue = ?, is_online = ?, description = ?,
                                      category = ?, contact_email = ?, contact_phone = ?, updated_at = UTC_TIMESTAMP(6)
                    WHERE id = ?
                    """, newPrice, f.name(), f.startsAt(), f.endsAt(), f.venue(), f.online(), f.description(), f.category(),
                    f.contactEmail(), f.contactPhone(), id);
            List<EventChangeNotifier.Change> changes = new ArrayList<>();
            EventChangeNotifier.diff(changes, "name", before.name(), f.name());
            EventChangeNotifier.diff(changes, "startsAt", iso(before.startsAt()), iso(f.startsAt()));
            EventChangeNotifier.diff(changes, "endsAt", iso(before.endsAt()), iso(f.endsAt()));
            EventChangeNotifier.diff(changes, "venue", before.venue(), f.venue());
            EventChangeNotifier.diff(changes, "online", Boolean.toString(before.online()), Boolean.toString(f.online()));
            EventChangeNotifier.diff(changes, "price", Integer.toString(oldPrice), Integer.toString(newPrice));
            EventChangeNotifier.diff(changes, "description", before.description(), f.description());
            EventChangeNotifier.diff(changes, "contactEmail", before.contactEmail(), f.contactEmail());
            EventChangeNotifier.diff(changes, "contactPhone", before.contactPhone(), f.contactPhone());
            // The category only picks the poster artwork, so changing it is not worth a notification.
            return notifier.notifyAttendees(id, changes);
        });
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("event", find(id).orElseThrow().event());
        body.put("notified", notified);
        return body;
    }

    /** Organisers only (SecurityConfig), own events. Stops new holds and confirmations at once. */
    @PostMapping("/api/events/{id}/booking/close")
    public EventView closeBooking(@AuthenticationPrincipal AuthUser me, @PathVariable long id) {
        return setBookingClosed(me, id, true);
    }

    /** Organisers only (SecurityConfig), own events. Booking still closes at the start time. */
    @PostMapping("/api/events/{id}/booking/open")
    public EventView openBooking(@AuthenticationPrincipal AuthUser me, @PathVariable long id) {
        return setBookingClosed(me, id, false);
    }

    private EventView setBookingClosed(AuthUser me, long id, boolean closed) {
        find(id).filter(r -> r.createdBy() == me.id())
                .orElseThrow(() -> ApiException.notFound("EVENT_NOT_FOUND", "Event not found."));
        // Taken under the event lock, the same lock every hold and confirm takes, so no hold can
        // slip in between the organiser closing booking and the change being visible.
        tx.run(() -> {
            jdbc.queryForObject("SELECT id FROM events WHERE id = ? FOR UPDATE", Long.class, id);
            return jdbc.update(closed
                    ? "UPDATE events SET booking_closed_at = UTC_TIMESTAMP(6) WHERE id = ? AND booking_closed_at IS NULL"
                    : "UPDATE events SET booking_closed_at = NULL WHERE id = ?", id);
        });
        return find(id).orElseThrow().event();
    }

    private static String iso(LocalDateTime value) {
        return value == null ? null : Times.utc(value).toString();
    }

    private static final Pattern EMAIL = Pattern.compile("^[^@\\s]{1,64}@[^@\\s]+\\.[^@\\s]{2,}$");
    private static final Pattern PHONE = Pattern.compile("^\\+?[0-9 ()-]{6,30}$");

    private static Fields validate(String rawName, String rawStart, String rawEnd, String rawVenue, Boolean rawOnline,
                                   String rawDescription, String rawCategory, String rawEmail, String rawPhone) {
        String name = rawName == null ? "" : rawName.trim();
        if (name.isEmpty() || name.length() > 200) {
            throw ApiException.badRequest("INVALID_NAME", "Event name must be 1 to 200 characters.");
        }
        LocalDateTime startsAt = null;
        if (rawStart != null && !rawStart.isBlank()) {
            try {
                startsAt = LocalDateTime.ofInstant(Instant.parse(rawStart.trim()), ZoneOffset.UTC);
            } catch (DateTimeParseException e) {
                throw ApiException.badRequest("INVALID_START", "Start time must be an ISO-8601 UTC timestamp.");
            }
        }
        LocalDateTime endsAt = null;
        if (rawEnd != null && !rawEnd.isBlank()) {
            try {
                endsAt = LocalDateTime.ofInstant(Instant.parse(rawEnd.trim()), ZoneOffset.UTC);
            } catch (DateTimeParseException e) {
                throw ApiException.badRequest("INVALID_END", "End time must be an ISO-8601 UTC timestamp.");
            }
            if (startsAt == null) {
                throw ApiException.badRequest("INVALID_END", "Set a start time before adding an end time.");
            }
            if (!endsAt.isAfter(startsAt)) {
                throw ApiException.badRequest("INVALID_END", "End time must be after the start time.");
            }
        }
        String venue = trimToNull(rawVenue);
        if (venue != null && venue.length() > 200) {
            throw ApiException.badRequest("INVALID_VENUE", "Venue must be 200 characters or fewer.");
        }
        String description = trimToNull(rawDescription);
        if (description != null && description.length() > 2000) {
            throw ApiException.badRequest("INVALID_DESCRIPTION", "Description must be 2000 characters or fewer.");
        }
        String category = trimToNull(rawCategory);
        if (category != null && !CATEGORIES.contains(category)) {
            throw ApiException.badRequest("INVALID_CATEGORY",
                    "Category must be one of " + String.join(", ", CATEGORIES) + ", or left empty.");
        }
        String email = trimToNull(rawEmail);
        if (email != null && (email.length() > 254 || !EMAIL.matcher(email).matches())) {
            throw ApiException.badRequest("INVALID_CONTACT_EMAIL", "Enter a valid contact email address.");
        }
        String phone = trimToNull(rawPhone);
        if (phone != null && !PHONE.matcher(phone).matches()) {
            throw ApiException.badRequest("INVALID_CONTACT_PHONE",
                    "Enter a contact phone number of 6 to 30 characters: digits, spaces, +, - and brackets.");
        }
        return new Fields(name, startsAt, endsAt, venue, Boolean.TRUE.equals(rawOnline), description, category,
                email, phone);
    }


    private Optional<Row> find(long id) {
        return jdbc.query(select + " WHERE e.id = ?", ROW, id).stream().findFirst();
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
