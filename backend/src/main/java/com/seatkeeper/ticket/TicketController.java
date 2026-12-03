package com.seatkeeper.ticket;

import java.time.DateTimeException;
import java.time.Instant;
import java.time.ZoneId;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.seatkeeper.auth.AuthUser;
import com.seatkeeper.common.ApiException;

/** The downloadable ticket for an attendee, and the entry check for an organiser. */
@RestController
public class TicketController {

    private static final Logger log = LoggerFactory.getLogger(TicketController.class);

    private final TicketService tickets;

    public TicketController(TicketService tickets) {
        this.tickets = tickets;
    }

    /**
     * Attendees only (SecurityConfig), and only their own confirmed bookings (TicketService).
     * {@code tz} is the browser's IANA time zone, such as Asia/Kolkata, so the printed times match
     * what the attendee saw in the app; without it the ticket uses UTC and says so.
     */
    @GetMapping("/api/bookings/{bookingId}/ticket")
    public ResponseEntity<byte[]> download(@AuthenticationPrincipal AuthUser me, @PathVariable long bookingId,
                                           @RequestParam(required = false) String tz) {
        ZoneId zone = zone(tz);
        TicketService.TicketData data = tickets.ticketFor(me, bookingId);
        byte[] pdf;
        try {
            pdf = TicketPdf.render(data, zone, Instant.now());
        } catch (RuntimeException e) {
            log.error("Ticket PDF failed for booking {}", bookingId, e);
            throw new ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "TICKET_UNAVAILABLE",
                    "The ticket could not be created. Please try again.");
        }
        String filename = "SeatKeeper-ticket-" + data.bookingRef() + ".pdf";
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_PDF)
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(filename).build().toString())
                .cacheControl(CacheControl.noStore())
                .body(pdf);
    }

    /** Organisers only (SecurityConfig): look up a ticket's entry code for one of their own events. */
    @GetMapping("/api/organiser/tickets/{code}")
    public TicketService.CheckView check(@AuthenticationPrincipal AuthUser me, @PathVariable String code) {
        return tickets.check(me, code);
    }

    /** Organisers only (SecurityConfig): admit a ticket at the door, marking it used (once). */
    @PostMapping("/api/organiser/tickets/{code}/check-in")
    public TicketService.CheckView checkIn(@AuthenticationPrincipal AuthUser me, @PathVariable String code) {
        return tickets.checkIn(me, code);
    }

    private static ZoneId zone(String tz) {
        if (tz == null || tz.isBlank()) {
            return ZoneId.of("UTC");
        }
        try {
            return ZoneId.of(tz.trim());
        } catch (DateTimeException e) {
            throw ApiException.badRequest("INVALID_TIMEZONE", "tz must be a time zone such as Asia/Kolkata.");
        }
    }
}
