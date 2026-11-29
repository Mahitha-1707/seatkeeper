package com.seatkeeper.booking;

import java.time.LocalDateTime;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Materialises expired holds as status EXPIRED (G2).
 *
 * Correctness never depends on this worker: availability, hold and confirm all treat a HELD
 * row as dead once database time is at or after expires_at. The worker only makes the stored
 * state match, for My Bookings and reporting.
 *
 * Safe across restarts and multiple instances: it keeps no state, and for each event it takes
 * the same event-row lock as every other inventory change, then runs a guarded UPDATE
 * (status = 'HELD' AND expires_at <= now). Two instances sweeping the same event serialize on
 * the lock and the second finds nothing left to update. A hold confirmed or cancelled first is
 * no longer HELD, so expiry can never touch it, and vice versa.
 */
@Component
public class HoldExpiryWorker {

    private static final Logger log = LoggerFactory.getLogger(HoldExpiryWorker.class);

    private final JdbcTemplate jdbc;
    private final Inventory inventory;
    private final InventoryTransactions tx;
    private final boolean enabled;
    private final int overdueAlertSeconds;

    public HoldExpiryWorker(JdbcTemplate jdbc, Inventory inventory, InventoryTransactions tx,
                            @Value("${app.expiry-cleanup.enabled:true}") boolean enabled,
                            @Value("${app.expiry-cleanup.overdue-alert-seconds:300}") int overdueAlertSeconds) {
        this.jdbc = jdbc;
        this.inventory = inventory;
        this.tx = tx;
        this.enabled = enabled;
        this.overdueAlertSeconds = overdueAlertSeconds;
    }

    @Scheduled(fixedDelayString = "${app.expiry-cleanup.interval-ms:15000}",
               initialDelayString = "${app.expiry-cleanup.initial-delay-ms:20000}")
    public void scheduledSweep() {
        if (enabled) {
            sweep();
        }
    }

    /** Runs one pass and returns how many holds were marked EXPIRED. */
    public int sweep() {
        int total = 0;
        List<Long> eventIds = jdbc.queryForList("""
                SELECT DISTINCT event_id FROM holds
                WHERE status = 'HELD' AND expires_at <= UTC_TIMESTAMP(6)
                LIMIT 200
                """, Long.class);
        for (Long eventId : eventIds) {
            try {
                total += tx.run(() -> {
                    inventory.lockEvent(eventId).orElseThrow();
                    LocalDateTime now = inventory.dbNow();
                    return jdbc.update("""
                            UPDATE holds SET status = 'EXPIRED', updated_at = ?
                            WHERE event_id = ? AND status = 'HELD' AND expires_at <= ?
                            """, now, eventId, now);
                });
            } catch (RuntimeException e) {
                log.warn("hold_expiry_sweep_failed event_id={} error={}", eventId, e.getClass().getSimpleName());
            }
        }
        if (total > 0) {
            log.info("hold_expiry_sweep expired_holds={} events={}", total, eventIds.size());
        }
        warnIfOverdue();
        return total;
    }

    private void warnIfOverdue() {
        Long overdue = jdbc.queryForObject("""
                SELECT COUNT(*) FROM holds
                WHERE status = 'HELD' AND expires_at <= UTC_TIMESTAMP(6) - INTERVAL ? SECOND
                """, Long.class, overdueAlertSeconds);
        if (overdue != null && overdue > 0) {
            log.warn("hold_expiry_cleanup_overdue held_rows_past_deadline={} threshold_seconds={}",
                    overdue, overdueAlertSeconds);
        }
    }
}
