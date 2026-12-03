import { useCallback, useState } from 'react';
import { Link, useParams } from 'react-router-dom';
import * as api from '../api.js';
import { serverNow, syncClock } from '../clock.js';
import { messageFor } from '../errors.js';
import { amountDue, bookingClosed, formatEventDate, formatTime, phaseLabel, placeLabel, priceLabel, seats } from '../format.js';
import { usePageTitle, usePolling } from '../hooks.js';
import Notice from '../components/Notice.jsx';
import Poster, { categoryLabel, posterAccent } from '../components/Poster.jsx';
import { BookedSummary, BookedTicket, DownloadTicketButton, HoldTicket } from '../components/Ticket.jsx';
import { useAuth } from '../auth.jsx';

const POLL_MS = 5000;
// Mirrors the server limit (app.limits.max-seats-per-hold); the server is the authority.
const MAX_PER_HOLD = 10;

function QuantityPicker({ value, max, onChange }) {
  const clamp = (n) => Math.min(Math.max(n, 1), max);
  return (
    <div className="field">
      <label htmlFor="qty">Number of seats</label>
      <div className="qty">
        <button type="button" onClick={() => onChange(clamp(value - 1))} disabled={value <= 1} aria-label="One fewer seat">
          <span aria-hidden="true">&minus;</span>
        </button>
        <input
          id="qty"
          type="number"
          inputMode="numeric"
          min="1"
          max={max}
          step="1"
          value={value}
          onChange={(e) => {
            const n = parseInt(e.target.value, 10);
            onChange(Number.isNaN(n) ? 1 : clamp(n));
          }}
          aria-describedby="qty-hint"
        />
        <button type="button" onClick={() => onChange(clamp(value + 1))} disabled={value >= max} aria-label="One more seat">
          <span aria-hidden="true">+</span>
        </button>
      </div>
      <p id="qty-hint" className="hint">Up to {seats(max)} in one hold right now.</p>
    </div>
  );
}

/** Seats available, in words and as a bar. Text carries the meaning; the bar only supports it. */
function SeatCount({ event }) {
  const taken = event.capacity - event.available;
  const soldOut = event.available <= 0;
  return (
    <div className="seat-count">
      <p aria-live="polite">
        {soldOut ? (
          <span className="seat-count-big seat-count-out">Sold out</span>
        ) : (
          <>
            <span className="seat-count-big">{event.available}</span>{' '}
            <span className="seat-count-label">{event.available === 1 ? 'seat available' : 'seats available'}</span>
          </>
        )}
        <span className="seat-count-of"> of {event.capacity}</span>
      </p>
      <progress className="meter" max={event.capacity} value={taken}
                aria-label={`${taken} of ${event.capacity} seats taken or on hold`} />
    </div>
  );
}

export default function EventDetailsPage() {
  const { id } = useParams();
  const { user } = useAuth();
  // Organisers see the event read-only: they cannot hold seats, and My bookings is attendee-only.
  const organiser = user?.role === 'ORGANISER';
  const [event, setEvent] = useState(null);
  const [holds, setHolds] = useState([]);
  const [booked, setBooked] = useState([]);
  const [loadError, setLoadError] = useState(null);
  const [notFound, setNotFound] = useState(false);
  const [quantity, setQuantity] = useState(1);
  const [busy, setBusy] = useState(false);
  const [notice, setNotice] = useState(null);
  const [confirmed, setConfirmed] = useState(null);
  usePageTitle(event ? event.name : 'Event');

  const refresh = useCallback(async () => {
    try {
      const [e, mine] = await Promise.all([api.getEvent(id), organiser ? null : api.myBookings()]);
      if (mine) {
        syncClock(mine.serverTime);
        setHolds(mine.holds.filter((h) => h.status === 'HELD' && String(h.eventId) === String(id)));
        setBooked(mine.bookings.filter((b) => b.status === 'CONFIRMED' && String(b.eventId) === String(id)));
      }
      setEvent(e);
      setLoadError(null);
    } catch (err) {
      if (err.code === 'EVENT_NOT_FOUND') setNotFound(true);
      else setLoadError(messageFor(err));
    }
  }, [id, organiser]);

  usePolling(refresh, POLL_MS);

  const onChanged = useCallback((next) => {
    if (next) setNotice(next);
    refresh();
  }, [refresh]);

  const onConfirmed = useCallback((booking) => {
    setNotice(null);
    setConfirmed(booking);
    refresh();
  }, [refresh]);

  const onHold = async (e) => {
    e.preventDefault();
    setBusy(true);
    setNotice(null);
    setConfirmed(null);
    const wanted = Math.min(quantity, maxQty);
    try {
      const hold = await api.holdSeats(event.id, wanted);
      syncClock(hold.serverTime);
      setQuantity(1);
      // Show the ticket at once from the server's answer; the refresh below reconciles the rest.
      setHolds([hold]);
      await refresh();
    } catch (err) {
      if (err.code === 'NOT_ENOUGH_SEATS' && typeof err.details?.available === 'number') {
        // Someone else took seats first: show the true count and offer what is left.
        const n = err.details.available;
        setQuantity(Math.max(1, n));
        setNotice({ kind: 'warning', text: `Only ${seats(n)} ${n === 1 ? 'is' : 'are'} available now. Choose ${seats(n)} to continue.` });
      } else if (err.code === 'BOOKING_CLOSED') {
        setNotice({ kind: 'info', text: err.details?.reason === 'ORGANISER'
          ? 'Booking closed: the organiser has closed booking for this event.'
          : 'Booking closed: this event has started.' });
      } else if (err.code === 'SOLD_OUT') {
        setNotice({ kind: 'warning', text: 'Sold out. Other people took the last seats while you were choosing. Seats from expired or cancelled holds come back here, so check again shortly.' });
      } else {
        setNotice({ kind: 'error', text: messageFor(err) });
      }
      refresh();
    } finally {
      setBusy(false);
    }
  };

  if (notFound) {
    return (
      <div className="empty">
        <h1>Event not found</h1>
        <p className="muted">This event does not exist or was removed.</p>
        <div className="actions"><Link className="btn btn-primary" to="/events">Explore events</Link></div>
      </div>
    );
  }

  if (!event) {
    return loadError ? (
      <Notice kind="error" action={<button type="button" className="btn btn-secondary btn-small" onClick={refresh}>Try again</button>}>
        Could not load this event. {loadError}
      </Notice>
    ) : (
      <div aria-busy="true" aria-label="Loading event" className="event-layout">
        <div className="event-main"><div className="skeleton skeleton-hero" /><div className="skeleton skeleton-line" /></div>
        <div className="skeleton skeleton-panel" />
      </div>
    );
  }

  const soldOut = event.available <= 0;
  const closed = bookingClosed(event);
  // Holds end when booking closes, so near the start the hold is shorter than 2 minutes.
  const msToStart = event.startsAt ? Date.parse(event.startsAt) - serverNow() : Infinity;
  const maxQty = Math.max(1, Math.min(event.available, event.capacity, MAX_PER_HOLD));
  const shown = Math.min(quantity, maxQty);
  const hold = holds[0];
  const category = categoryLabel(event.category);

  let panel;
  if (organiser) {
    panel = (
      <>
        <h2 id="book-title">Seats</h2>
        <SeatCount event={event} />
        <p className="muted">Organiser accounts manage events and cannot book seats. To book, sign in with an attendee account.</p>
        <Link className="btn btn-secondary btn-block" to="/organiser">Go to my events</Link>
      </>
    );
  } else if (confirmed) {
    panel = (
      <>
        <h2 id="book-title" className="visually-hidden">Your booking</h2>
        <BookedTicket booking={confirmed} event={event} animate>
          <p className="ticket-instruction" role="status">Booking confirmed: {seats(confirmed.quantity)} for {event.name}.</p>
          <div className="ticket-actions">
            <DownloadTicketButton booking={confirmed} eventName={event.name} onResult={setNotice} />
            <Link className="btn btn-secondary btn-block" to="/bookings">View My bookings</Link>
            <button type="button" className="btn btn-secondary btn-block" onClick={() => setConfirmed(null)}>Book more seats</button>
          </div>
        </BookedTicket>
      </>
    );
  } else if (hold) {
    panel = (
      <>
        <h2 id="book-title" className="visually-hidden">Your hold</h2>
        <HoldTicket key={hold.id} hold={hold} event={event} onChanged={onChanged} onConfirmed={onConfirmed} />
      </>
    );
  } else if (closed) {
    const ended = event.phase === 'COMPLETED';
    panel = (
      <>
        <h2 id="book-title">{ended ? 'Event ended' : 'Booking closed'}</h2>
        <p className="muted">
          {ended
            ? `This event has finished${event.endsAt ? ` (ended ${formatEventDate(event.endsAt)})` : ''}. Booking is closed.`
            : event.phase === 'ONGOING'
              ? `This event is happening now${event.endsAt ? ` until ${formatEventDate(event.endsAt)}` : ''}. Booking closed when it started.`
              : event.bookingClosedAt
                ? 'The organiser has closed booking for this event.'
                : `Booking closed when this event started (${formatEventDate(event.startsAt)}).`}
        </p>
        <button type="button" className="btn btn-primary btn-block" disabled>{ended ? 'Event ended' : 'Booking closed'}</button>
        <p className="hint">Tickets you already booked stay valid. Find them in <Link to="/bookings">My bookings</Link>.</p>
      </>
    );
  } else {
    panel = (
      <>
        <h2 id="book-title">Book seats</h2>
        <SeatCount event={event} />
        {soldOut ? (
          <>
            <button type="button" className="btn btn-primary btn-block" disabled>Sold out</button>
            <p className="hint">All seats are booked or on hold. Seats from expired or cancelled holds return here automatically, so check back shortly.</p>
          </>
        ) : (
          <form className="form" onSubmit={onHold}>
            <QuantityPicker value={shown} max={maxQty} onChange={setQuantity} />
            {event.price > 0 && (
              <p className="booking-total" role="status">
                <span>Pay</span> <strong>{amountDue(event, shown)}</strong>
              </p>
            )}
            <button type="submit" className="btn btn-primary btn-block" disabled={busy} aria-busy={busy || undefined}>
              {busy ? 'Holding seats...' : `Hold ${seats(shown)}`}
            </button>
            <p className="hint">
              {msToStart < 120000
                ? `Booking closes when the event starts at ${formatTime(event.startsAt)}, so a hold ends then.`
                : 'Seats are held for 2 minutes while you confirm, then released if unconfirmed.'}
            </p>
          </form>
        )}
      </>
    );
  }

  return (
    <article aria-labelledby="event-title" className="event-page" style={{ '--accent': posterAccent(event) }}>
      <p className="crumb"><Link to="/events">All events</Link></p>
      <div className="event-layout">
        <div className="event-main">
          <div className="event-hero"><Poster event={event} /></div>
          <p className="eyebrow">
            {category}{category ? ' ' : ''}
            {event.phase && event.phase !== 'UPCOMING' && (
              <span className={`phase-badge is-${event.phase.toLowerCase()}`}>{phaseLabel(event.phase)}</span>
            )}
          </p>
          <h1 id="event-title" className="event-title">{event.name}</h1>
          <dl className="facts">
            <div><dt>When</dt><dd>{formatEventDate(event.startsAt)}{event.startsAt && event.endsAt ? ` to ${formatTime(event.endsAt)}` : ''}</dd></div>
            <div><dt>Where</dt><dd>{placeLabel(event)}</dd></div>
            <div><dt>Price</dt><dd>{priceLabel(event)}</dd></div>
            <div><dt>Capacity</dt><dd>{seats(event.capacity)}, fixed</dd></div>
          </dl>
        </div>

        <aside className="booking-panel" aria-labelledby="book-title">
          {notice && (
            <Notice kind={notice.kind} onDismiss={() => setNotice(null)}
                    action={notice.recover && !soldOut && !closed && !hold && (
                      <button type="button" className="btn btn-primary btn-small"
                              onClick={() => { setNotice(null); document.getElementById('qty')?.focus(); }}>
                        Hold seats again
                      </button>
                    )}>
              {notice.text}
            </Notice>
          )}
          {loadError && <Notice kind="warning">Seat counts may be out of date. {loadError}</Notice>}
          {panel}
          {!organiser && !confirmed && <BookedSummary bookings={booked} />}
        </aside>

        <section className="event-about" aria-labelledby="about-title">
          <h2 id="about-title">About this event</h2>
          {event.description
            ? <p className="description">{event.description}</p>
            : <p className="muted">The organiser has not added a description.</p>}
          {(event.contactEmail || event.contactPhone) && (
            <div className="event-contact">
              <h3>Questions about this event?</h3>
              <p className="muted small">Contact the organiser:</p>
              <ul className="contact-list">
                {event.contactEmail && (
                  <li><span className="contact-kind">Email</span> <a href={`mailto:${event.contactEmail}`}>{event.contactEmail}</a></li>
                )}
                {event.contactPhone && (
                  <li><span className="contact-kind">Phone</span> <a href={`tel:${event.contactPhone.replace(/[^0-9+]/g, '')}`}>{event.contactPhone}</a></li>
                )}
              </ul>
            </div>
          )}
        </section>
      </div>
    </article>
  );
}
