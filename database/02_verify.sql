-- Seatkeeper: verification queries. Run in MySQL Workbench after Spring Boot
-- has started once (Flyway creates the tables on startup).

USE seatbook;

-- 1. Flyway history: V1 should be listed with success = 1.
SELECT installed_rank, version, description, success, installed_on
FROM flyway_schema_history ORDER BY installed_rank;

-- 2. Tables.
SHOW TABLES;

-- 3. Unique, foreign key and check constraints.
SELECT table_name, constraint_name, constraint_type
FROM information_schema.table_constraints
WHERE table_schema = 'seatbook'
ORDER BY table_name, constraint_type, constraint_name;

-- 4. Users and roles (never shows password hashes).
SELECT id, email, display_name, role, created_at FROM users ORDER BY id;

-- 5. Live seat counts per event. This is the same rule the API uses:
--    available = capacity - unexpired HELD holds - CONFIRMED bookings.
SELECT e.id,
       e.name,
       e.capacity,
       COALESCE((SELECT SUM(h.quantity) FROM holds h
                 WHERE h.event_id = e.id AND h.status = 'HELD'
                   AND h.expires_at > UTC_TIMESTAMP(6)), 0) AS seats_on_hold,
       COALESCE((SELECT SUM(b.quantity) FROM bookings b
                 WHERE b.event_id = e.id AND b.status = 'CONFIRMED'), 0) AS seats_booked,
       e.capacity
         - COALESCE((SELECT SUM(h.quantity) FROM holds h
                     WHERE h.event_id = e.id AND h.status = 'HELD'
                       AND h.expires_at > UTC_TIMESTAMP(6)), 0)
         - COALESCE((SELECT SUM(b.quantity) FROM bookings b
                     WHERE b.event_id = e.id AND b.status = 'CONFIRMED'), 0) AS available
FROM events e
ORDER BY e.id;

-- 6. Holds with their effective status (EXPIRED is derived, never stored).
SELECT h.id, h.event_id, u.email, h.quantity, h.status AS stored_status,
       CASE WHEN h.status = 'HELD' AND h.expires_at <= UTC_TIMESTAMP(6)
            THEN 'EXPIRED' ELSE h.status END AS effective_status,
       h.created_at, h.expires_at, UTC_TIMESTAMP(6) AS db_now_utc
FROM holds h JOIN users u ON u.id = h.user_id
ORDER BY h.id DESC;

-- 7. Bookings.
SELECT b.id, b.hold_id, b.event_id, u.email, b.quantity, b.status, b.created_at, b.cancelled_at
FROM bookings b JOIN users u ON u.id = b.user_id
ORDER BY b.id DESC;

-- 8. Stored idempotent confirmations.
SELECT c.id, u.email, c.idempotency_key, c.hold_id, c.booking_id, c.response_status, c.created_at
FROM confirmations c JOIN users u ON u.id = c.user_id
ORDER BY c.id DESC;

-- 9. Invariant checks. Every row returned here is a bug; expect empty results.
--    9a. Events where held + booked seats exceed capacity.
SELECT e.id, e.capacity,
       COALESCE((SELECT SUM(h.quantity) FROM holds h WHERE h.event_id = e.id
                 AND h.status = 'HELD' AND h.expires_at > UTC_TIMESTAMP(6)), 0)
     + COALESCE((SELECT SUM(b.quantity) FROM bookings b WHERE b.event_id = e.id
                 AND b.status = 'CONFIRMED'), 0) AS used
FROM events e
HAVING used > e.capacity;

--    9b. Confirmed holds without exactly one booking.
SELECT h.id, COUNT(b.id) AS bookings
FROM holds h LEFT JOIN bookings b ON b.hold_id = h.id
WHERE h.status = 'CONFIRMED'
GROUP BY h.id
HAVING bookings <> 1;
