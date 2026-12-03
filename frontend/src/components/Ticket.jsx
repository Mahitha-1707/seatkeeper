import { useEffect, useRef, useState } from 'react';
import { Link } from 'react-router-dom';
import * as api from '../api.js';
import { msUntil } from '../clock.js';
import { messageFor } from '../errors.js';
import { amountDue, bookingRef, formatCountdown, formatEventDate, formatTime, placeLabel, seats } from '../format.js';
import { useTick } from '../hooks.js';
import Poster, { posterAccent } from './Poster.jsx';

// Screen readers hear these milestones once each, never the per-second timer.
const MILESTONES = [60, 30, 10];
const URGENT_SECONDS = 30;

/**
 * The admission ticket: event poster, title, date and place, the seat count, a perforation, and a
 * stub. The stub holds the countdown while seats are held and the BOOKED stamp once confirmed; the
 * rest of the ticket stays exactly where it was, so the held ticket visibly becomes the booking.
 *
 * `event` needs { id, name, category?, startsAt?, venue?, online? }; missing details read as
 * "to be announced".
 */
export function TicketShell({ event, headline, quantityLabel, stub, compact = false, muted = false, labelledBy }) {
  return (
    <article className={`ticket${compact ? ' ticket-compact' : ''}${muted ? ' ticket-muted' : ''}`}
             style={{ '--accent': posterAccent(event) }} aria-labelledby={labelledBy}>
      <div className="ticket-art"><Poster event={event} /></div>
      <div className="ticket-body">
        {headline}
        <p className="ticket-title">{event.name}</p>
        <p className="ticket-meta">
          <span>{formatEventDate(event.startsAt)}</span>
          <span>{placeLabel(event)}</span>
        </p>
        <p className="ticket-qty">{quantityLabel}</p>
      </div>
      <div className="ticket-perf" aria-hidden="true" />
      <div className="ticket-stub">{stub}</div>
    </article>
  );
}

/**
 * An active hold as a ticket with a live countdown from the server's expiry time (so a refresh
 * shows the true time left, never a fresh timer), Confirm booking and Cancel hold.
 * `onConfirmed(booking)` fires only after the server has committed the booking.
 * `onChanged(notice)` reports a cancel, an expiry or a failure; notice is { kind, text, recover? }.
 */
export function HoldTicket({ hold, event, onChanged, onConfirmed, compact = false }) {
  useTick(500);
  const [busy, setBusy] = useState(null);
  const [error, setError] = useState(null);
  const [retryable, setRetryable] = useState(false);
  const [announcement, setAnnouncement] = useState('');
  const announced = useRef(new Set());
  const expiredNotified = useRef(false);
  const titleId = `hold-${hold.id}-title`;

  const remaining = msUntil(hold.expiresAt);
  const expired = remaining <= 0;
  const secondsLeft = Math.ceil(remaining / 1000);
  const urgent = secondsLeft <= URGENT_SECONDS;

  useEffect(() => {
    for (const m of MILESTONES) {
      if (secondsLeft <= m && secondsLeft > 0 && !announced.current.has(m)) {
        MILESTONES.filter((x) => x >= m).forEach((x) => announced.current.add(x));
        setAnnouncement(m === 60 ? 'One minute left to confirm your hold.' : `${m} seconds left to confirm your hold.`);
        break;
      }
    }
  }, [secondsLeft]);

  // Near the start a hold is cut short to end exactly when booking closes.
  const endsAtStart = Boolean(event?.startsAt) && Date.parse(hold.expiresAt) >= Date.parse(event.startsAt);

  useEffect(() => {
    // A confirm already sent near the deadline is left to finish: the server's answer decides.
    if (expired && busy !== 'confirm' && !expiredNotified.current) {
      expiredNotified.current = true;
      onChanged?.(endsAtStart
        ? {
          kind: 'warning',
          text: `Booking closed when the event started at ${formatTime(hold.expiresAt)}, so your hold on ${seats(hold.quantity)} was released.`,
        }
        : {
          kind: 'warning',
          text: `Your hold on ${seats(hold.quantity)} expired at ${formatTime(hold.expiresAt)}, so ${hold.quantity === 1 ? 'it' : 'they'} went back on sale.`,
          recover: { eventId: hold.eventId },
        });
    }
  }, [expired, busy, endsAtStart, hold.eventId, hold.expiresAt, hold.quantity, onChanged]);

  const onConfirm = async () => {
    setBusy('confirm');
    setError(null);
    try {
      // The same Idempotency-Key is reused for every retry of this hold (see api.confirmHold).
      const booking = await api.confirmHold(hold.id);
      onConfirmed?.(booking);
    } catch (err) {
      if (err.retryable) {
        setRetryable(true);
        setError('We could not tell whether the booking went through. Press Try again: it repeats the same request, so you cannot be booked twice.');
      } else {
        expiredNotified.current = true; // the server's answer replaces the timer's own expiry note
        onChanged?.({ kind: 'error', text: messageFor(err), recover: err.code === 'HOLD_EXPIRED' && !endsAtStart ? { eventId: hold.eventId } : undefined });
      }
    } finally {
      setBusy(null);
    }
  };

  const onCancel = async () => {
    setBusy('cancel');
    setError(null);
    try {
      const result = await api.cancelHold(hold.id);
      onChanged?.({
        kind: 'info',
        text: result.seatsReleased > 0 ? `Hold cancelled. ${seats(result.seatsReleased)} went back on sale.` : 'This hold was already released.',
      });
    } catch (err) {
      setError(messageFor(err));
    } finally {
      setBusy(null);
    }
  };

  if (expired && busy !== 'confirm') return null;

  const ev = { id: hold.eventId, name: hold.eventName, ...event };
  return (
    <div className="ticket-wrap">
      <TicketShell
        event={ev}
        compact={compact}
        labelledBy={titleId}
        headline={<h3 id={titleId} className="ticket-status ticket-status-held">On hold</h3>}
        quantityLabel={[`${seats(hold.quantity)} held`, amountDue(ev, hold.quantity)].filter(Boolean).join(' · ')}
        stub={(
          <div className={`ticket-timer${urgent ? ' is-urgent' : ''}`}>
            <time dateTime={hold.expiresAt} className="ticket-clock">{formatCountdown(remaining)}</time>
            <span className="ticket-clock-label">{urgent ? 'Almost out of time' : 'Time remaining'}</span>
          </div>
        )}
      />
      <p className="ticket-instruction">
        {endsAtStart ? 'Confirm before the timer ends: booking closes when the event starts.' : 'Confirm before the timer ends.'}
      </p>
      <p className="visually-hidden" aria-live="polite">{announcement}</p>
      <div className="ticket-actions">
        <button type="button" className="btn btn-primary btn-block" onClick={onConfirm} disabled={busy !== null}
                aria-busy={busy === 'confirm' || undefined}>
          {busy === 'confirm' ? 'Confirming...' : retryable ? 'Try again' : 'Confirm booking'}
          {busy === null && !retryable && <span className="visually-hidden">: {seats(hold.quantity)} for {hold.eventName}</span>}
        </button>
        <button type="button" className="btn btn-secondary btn-block" onClick={onCancel} disabled={busy !== null}
                aria-busy={busy === 'cancel' || undefined}>
          {busy === 'cancel' ? 'Cancelling...' : 'Cancel hold'}
        </button>
      </div>
      {error && <p className="field-error" role="alert">{error}</p>}
    </div>
  );
}

/**
 * A confirmed booking. `animate` plays the one-off stamp (skipped for reduced motion); `children`
 * holds the actions under the ticket. `booking` is { id or bookingId, quantity, status }.
 */
export function BookedTicket({ booking, event, animate = false, compact = false, headingLevel = 3, children }) {
  const id = booking.bookingId ?? booking.id;
  const cancelled = booking.status === 'CANCELLED';
  const H = `h${headingLevel}`;
  const titleId = `booking-${id}-title`;
  return (
    <div className="ticket-wrap">
      <TicketShell
        event={event}
        compact={compact}
        muted={cancelled}
        labelledBy={titleId}
        headline={(
          <H id={titleId} className={`ticket-status ${cancelled ? 'ticket-status-cancelled' : 'ticket-status-booked'}`}>
            {cancelled ? 'Booking cancelled' : 'Booking confirmed'}
          </H>
        )}
        quantityLabel={[seats(booking.quantity), amountDue(event, booking.quantity)].filter(Boolean).join(' · ')}
        stub={(
          <div className="ticket-done">
            {cancelled
              ? <span className="stamp stamp-void" aria-hidden="true">Cancelled</span>
              : <span className={`stamp${animate ? ' stamp-in' : ''}`} aria-hidden="true">Booked</span>}
            <span className="ticket-ref">Ref {bookingRef(id)}</span>
          </div>
        )}
      />
      {children}
    </div>
  );
}

/**
 * Downloads the booking's PDF ticket (built on the server from the stored booking).
 * `onResult(notice)` reports success or the reason it failed; notice is { kind, text }.
 */
export function DownloadTicketButton({ booking, eventName, onResult, className = 'btn btn-primary btn-block' }) {
  const [busy, setBusy] = useState(false);
  const id = booking.bookingId ?? booking.id;
  const ref = bookingRef(id);
  const onClick = async () => {
    setBusy(true);
    try {
      const { filename } = await api.downloadTicket(id);
      onResult?.({ kind: 'success', text: `Ticket ${ref} downloaded as ${filename}. Show its QR code at the entrance.` });
    } catch (err) {
      onResult?.({ kind: 'error', text: `Could not download the ticket for ${ref}. ${messageFor(err)}` });
    } finally {
      setBusy(false);
    }
  };
  return (
    <button type="button" className={className} onClick={onClick} disabled={busy} aria-busy={busy || undefined}>
      {busy ? 'Preparing ticket...' : 'Download ticket'}
      {!busy && <span className="visually-hidden"> {ref}{eventName ? `, ${eventName}` : ''} (PDF)</span>}
    </button>
  );
}

/** A small "already booked" line for an event page, linking to My bookings. */
export function BookedSummary({ bookings }) {
  if (!bookings.length) return null;
  const total = bookings.reduce((n, b) => n + b.quantity, 0);
  return (
    <p className="booked-summary">
      You have booked {seats(total)} for this event ({bookings.map((b) => bookingRef(b.id)).join(', ')}).{' '}
      <Link to="/bookings">View in My bookings</Link>
    </p>
  );
}
