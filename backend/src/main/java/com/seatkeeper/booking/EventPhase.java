package com.seatkeeper.booking;

import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Where an event is in time, worked out from its real start and end times on every request, so it
 * moves from Upcoming to Ongoing to Completed by itself and never needs a status update:
 * <ul>
 *   <li>UPCOMING: before the start time, or no date yet ("to be announced");</li>
 *   <li>ONGOING: from the start time until the end time;</li>
 *   <li>COMPLETED: from the end time on.</li>
 * </ul>
 * An event with a start but no end time counts as ongoing until the end of its start day in the
 * app's time zone ({@code app.timezone}, Asia/Kolkata by default), then completed.
 *
 * The phase is computed by MySQL against UTC_TIMESTAMP(6), the same database clock the booking
 * cut-off uses, so the list, the event page and the booking rules always agree. Only UPCOMING
 * events can be booked (BookingService refuses holds and confirmations from the start time on).
 */
@Component
public class EventPhase {

    public static final String UPCOMING = "UPCOMING";
    public static final String ONGOING = "ONGOING";
    public static final String COMPLETED = "COMPLETED";
    public static final List<String> ALL = List.of(UPCOMING, ONGOING, COMPLETED);

    private final String offset;

    public EventPhase(@Value("${app.timezone:Asia/Kolkata}") String timezone) {
        ZoneOffset now = ZoneId.of(timezone).getRules().getOffset(Instant.now());
        // "+05:30"; UTC's id is "Z", which CONVERT_TZ does not accept.
        this.offset = now.getTotalSeconds() == 0 ? "+00:00" : now.getId();
    }

    /** When the event is over: its end time, or the end of its start day when it has none. */
    public String effectiveEnd(String alias) {
        String a = alias + ".";
        return "COALESCE(" + a + "ends_at, CONVERT_TZ(CAST(DATE_ADD(DATE(CONVERT_TZ(" + a + "starts_at, '+00:00', '"
                + offset + "')), INTERVAL 1 DAY) AS DATETIME), '" + offset + "', '+00:00'))";
    }

    /** SQL for the phase of the event row {@code alias}, as UPCOMING, ONGOING or COMPLETED. */
    public String sql(String alias) {
        String a = alias + ".";
        return "(CASE WHEN " + a + "starts_at IS NULL OR UTC_TIMESTAMP(6) < " + a + "starts_at THEN '" + UPCOMING + "'"
                + " WHEN UTC_TIMESTAMP(6) < " + effectiveEnd(alias) + " THEN '" + ONGOING + "'"
                + " ELSE '" + COMPLETED + "' END)";
    }
}
