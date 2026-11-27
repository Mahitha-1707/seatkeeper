package com.seatkeeper.booking;

import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

import com.seatkeeper.auth.AuthUser;

@RestController
public class BookingController {

    private final BookingService bookings;

    public BookingController(BookingService bookings) {
        this.bookings = bookings;
    }

    public record HoldRequest(Integer quantity) {
    }

    @PostMapping("/api/events/{eventId}/holds")
    public ResponseEntity<BookingService.HoldView> hold(@AuthenticationPrincipal AuthUser me,
                                                        @PathVariable long eventId,
                                                        @RequestBody HoldRequest req) {
        return ResponseEntity.status(HttpStatus.CREATED).body(bookings.createHold(me, eventId, req.quantity()));
    }

    /**
     * Returns the stored response byte-for-byte on a replay. The header
     * Idempotent-Replayed tells the client whether this call created the booking.
     */
    @PostMapping("/api/holds/{holdId}/confirm")
    public ResponseEntity<String> confirm(@AuthenticationPrincipal AuthUser me,
                                          @PathVariable long holdId,
                                          @RequestHeader("Idempotency-Key") String idempotencyKey) {
        BookingService.ConfirmResult result = bookings.confirm(me, holdId, idempotencyKey);
        return ResponseEntity.status(result.status())
                .contentType(MediaType.APPLICATION_JSON)
                .header("Idempotent-Replayed", Boolean.toString(result.replayed()))
                .body(result.body());
    }

    @PostMapping("/api/holds/{holdId}/cancel")
    public BookingService.CancelResult cancelHold(@AuthenticationPrincipal AuthUser me, @PathVariable long holdId) {
        return bookings.cancelHold(me, holdId);
    }

    @PostMapping("/api/bookings/{bookingId}/cancel")
    public BookingService.CancelResult cancelBooking(@AuthenticationPrincipal AuthUser me,
                                                     @PathVariable long bookingId) {
        return bookings.cancelBooking(me, bookingId);
    }

    @GetMapping("/api/me/bookings")
    public Map<String, Object> mine(@AuthenticationPrincipal AuthUser me) {
        return bookings.myBookings(me);
    }

    @GetMapping("/api/health")
    public Map<String, String> health() {
        return Map.of("status", "ok");
    }
}
