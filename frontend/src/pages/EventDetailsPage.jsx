import { useCallback, useState } from 'react';
import { Link, useParams } from 'react-router-dom';
import * as api from '../api.js';
import { syncClock } from '../clock.js';
import { messageFor } from '../errors.js';
import { availabilityLabel, formatEventDate, placeLabel, seats } from '../format.js';
import { usePageTitle, usePolling } from '../hooks.js';
import HoldPanel from '../components/HoldPanel.jsx';
import Notice from '../components/Notice.jsx';
import StatusBadge from '../components/StatusBadge.jsx';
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
        <button type="button" onClick={() => onChange(clamp(value - 1))} disabled={value <= 1} aria-label="One fewer seat">-</button>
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
        <button type="button" onClick={() => onChange(clamp(value + 1))} disabled={value >= max} aria-label="One more seat">+</button>
      </div>
      <p id="qty-hint" className="hint">Up to {max} {max === 1 ? 'seat' : 'seats'} right now.</p>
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
  const [loadError, setLoadError] = useState(null);
  const [notFound, setNotFound] = useState(false);
  const [quantity, setQuantity] = useState(1);
  const [busy, setBusy] = useState(false);
  const [notice, setNotice] = useState(null);
  usePageTitle(event ? event.name : 'Event');

  const refresh = useCallback(async () => {
    try {
      const [e, mine] = await Promise.all([api.getEvent(id), organiser ? null : api.myBookings()]);
      if (mine) {
        syncClock(mine.serverTime);
        setHolds(mine.holds.filter((h) => h.status === 'HELD' && String(h.eventId) === String(id)));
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

  const onHold = async (e) => {
    e.preventDefault();
    setBusy(true);
    setNotice(null);
    try {
      const hold = await api.holdSeats(event.id, quantity);
      syncClock(hold.serverTime);
      setQuantity(1);
      await refresh();
    } catch (err) {
      setNotice({ kind: 'error', text: messageFor(err) });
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
        <div className="actions"><Link className="btn btn-primary" to="/events">Back to events</Link></div>
      </div>
    );
  }

  if (!event) {
    return loadError ? (
      <Notice kind="error" action={<button type="button" className="btn btn-secondary btn-small" onClick={refresh}>Try again</button>}>
        Could not load this event. {loadError}
      </Notice>
    ) : (
      <div aria-busy="true" aria-label="Loading event" className="stack"><div className="skeleton" /><div className="skeleton" /></div>
    );
  }

  const soldOut = event.available <= 0;
  const maxQty = Math.max(1, Math.min(event.available, event.capacity, MAX_PER_HOLD));
  const hasActiveHold = holds.length > 0;

  return (
    <article aria-labelledby="event-title">
      <p className="small"><Link to="/events">All events</Link></p>
      <div className="page-head">
        <div>
          <h1 id="event-title">{event.name}</h1>
        </div>
      </div>

      {notice && (
        <div className="stack">
          <Notice kind={notice.kind} onDismiss={() => setNotice(null)}
                  action={notice.recover && !soldOut && !hasActiveHold && (
                    <button type="button" className="btn btn-primary btn-small"
                            onClick={() => document.getElementById('qty')?.focus()}>Hold seats again</button>
                  )}>
            {notice.text}
          </Notice>
        </div>
      )}
      {loadError && <Notice kind="warning">Seat counts may be out of date. {loadError}</Notice>}

      <div className="details-grid section">
        <div className="card-plain">
          <h2>About this event</h2>
          <dl className="facts">
            <dt>When</dt>
            <dd>{formatEventDate(event.startsAt)}</dd>
            <dt>Where</dt>
            <dd>{placeLabel(event)}</dd>
            <dt>Capacity</dt>
            <dd>{seats(event.capacity)}</dd>
          </dl>
          {event.description && <p className="description section">{event.description}</p>}
        </div>

        <aside className="card stack" aria-labelledby="book-title">
          <h2 id="book-title">{organiser ? 'Seats' : 'Book seats'}</h2>
          <div>
            <p className="availability" aria-live="polite">
              {soldOut ? <StatusBadge status="SOLD_OUT" /> : availabilityLabel(event)}
            </p>
            <progress className="meter" max={event.capacity} value={event.capacity - event.available}
                      aria-label={`${event.capacity - event.available} of ${event.capacity} seats taken or on hold`} />
          </div>

          {holds.map((hold) => <HoldPanel key={hold.id} hold={hold} onChanged={onChanged} />)}

          {organiser ? (
            <div className="stack">
              <p className="muted">Organiser accounts manage events and cannot book seats. To book, sign in with an attendee account.</p>
              <Link className="btn btn-secondary btn-block" to="/organiser">Go to my events</Link>
            </div>
          ) : hasActiveHold ? (
            <p className="hint">You can have one active hold per event. Confirm or cancel it to hold different seats.</p>
          ) : soldOut ? (
            <p className="muted">All seats are taken or on hold. Seats from expired or cancelled holds return here automatically, so check back shortly.</p>
          ) : (
            <form className="form" onSubmit={onHold}>
              <QuantityPicker value={Math.min(quantity, maxQty)} max={maxQty} onChange={setQuantity} />
              <button type="submit" className="btn btn-primary btn-block" disabled={busy}>
                {busy ? 'Holding seats...' : `Hold ${seats(Math.min(quantity, maxQty))}`}
              </button>
              <p className="hint">Seats are held for 2 minutes while you confirm. Unconfirmed seats are released automatically. Up to {MAX_PER_HOLD} seats per booking.</p>
            </form>
          )}
        </aside>
      </div>
    </article>
  );
}
