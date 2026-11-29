import { useCallback, useState } from 'react';
import { Link } from 'react-router-dom';
import * as api from '../api.js';
import { useAuth } from '../auth.jsx';
import { seats, syncClock } from '../clock.js';
import { usePolling } from '../hooks.js';
import HoldPanel from '../components/HoldPanel.jsx';
import Notice from '../components/Notice.jsx';

const POLL_MS = 5000;

function describeHoldError(err) {
  if (err.code === 'SOLD_OUT') return 'Sold out. No seats are available for this event right now.';
  return err.message;
}

function EventItem({ event, myHolds, onChanged }) {
  const [quantity, setQuantity] = useState('1');
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState(null);

  const parsed = Number(quantity);
  const valid = Number.isInteger(parsed) && parsed >= 1 && parsed <= event.capacity;
  const soldOut = event.available === 0;
  const inputId = `qty-${event.id}`;

  const onHold = async (e) => {
    e.preventDefault();
    if (!valid) {
      setError(`Enter a whole number from 1 to ${event.capacity}.`);
      return;
    }
    setBusy(true);
    setError(null);
    try {
      const hold = await api.holdSeats(event.id, parsed);
      syncClock(hold.serverTime);
      onChanged({ kind: 'success', text: `Holding ${seats(hold.quantity)} for ${hold.eventName}. Confirm within 2 minutes.` });
    } catch (err) {
      setError(describeHoldError(err));
      onChanged(null);
    } finally {
      setBusy(false);
    }
  };

  return (
    <li className="card event-card">
      <div className="event-head">
        <h2 className="event-name">{event.name}</h2>
        <p className={soldOut ? 'availability availability-none' : 'availability'}>
          {soldOut ? 'Sold out' : `${event.available} of ${event.capacity} seats available`}
        </p>
      </div>
      <progress
        className="seat-meter"
        max={event.capacity}
        value={event.capacity - event.available}
        aria-label={`${event.capacity - event.available} of ${event.capacity} seats taken or on hold`}
      />
      <p className="seat-meter-label">
        {event.capacity - event.available} taken or on hold
      </p>

      <form className="hold-form" onSubmit={onHold} noValidate>
        <label htmlFor={inputId}>Seats</label>
        <input
          id={inputId}
          type="number"
          inputMode="numeric"
          min="1"
          max={event.capacity}
          step="1"
          value={quantity}
          onChange={(e) => setQuantity(e.target.value)}
          aria-describedby={`${inputId}-hint`}
        />
        <button type="submit" className="btn btn-primary" disabled={busy || !valid}>
          {busy ? 'Holding...' : valid ? `Hold ${seats(parsed)}` : 'Hold seats'}
        </button>
        <span id={`${inputId}-hint`} className="hint">1 to {event.capacity}. Held for 2 minutes.</span>
      </form>
      <Notice kind="error">{error}</Notice>

      {myHolds.map((hold) => (
        <HoldPanel key={hold.id} hold={hold} onChanged={onChanged} />
      ))}
    </li>
  );
}

export default function EventsPage() {
  const { user } = useAuth();
  const [events, setEvents] = useState(null);
  const [holds, setHolds] = useState([]);
  const [loadError, setLoadError] = useState(null);
  const [notice, setNotice] = useState(null);

  const refresh = useCallback(async () => {
    try {
      const [list, mine] = await Promise.all([api.listEvents(), api.myBookings()]);
      syncClock(list.serverTime);
      setEvents(list.events);
      setHolds(mine.holds.filter((h) => h.status === 'HELD'));
      setLoadError(null);
    } catch (err) {
      setLoadError(err.message);
    }
  }, []);

  usePolling(refresh, POLL_MS);

  const onChanged = useCallback((next) => {
    if (next) setNotice(next);
    refresh();
  }, [refresh]);

  return (
    <section aria-labelledby="events-title">
      <div className="page-head">
        <h1 id="events-title">Events</h1>
        {user?.role === 'ORGANISER' && <Link className="btn btn-secondary" to="/events/new">Create event</Link>}
      </div>
      <p className="muted">Seat counts refresh every 5 seconds and after every hold, confirmation or cancellation.</p>

      {notice && <Notice kind={notice.kind} onDismiss={() => setNotice(null)}>{notice.text}</Notice>}
      {loadError && <Notice kind="error">Could not load events: {loadError}</Notice>}

      {events === null && !loadError && <p className="muted">Loading events...</p>}
      {events && events.length === 0 && (
        <p>No events yet.{user?.role === 'ORGANISER' ? ' Create the first one.' : ' Check back later.'}</p>
      )}
      {events && events.length > 0 && (
        <ul className="event-list">
          {events.map((event) => (
            <EventItem
              key={event.id}
              event={event}
              myHolds={holds.filter((h) => h.eventId === event.id)}
              onChanged={onChanged}
            />
          ))}
        </ul>
      )}
    </section>
  );
}
