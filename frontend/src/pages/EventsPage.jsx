import { useCallback, useState } from 'react';
import { Link } from 'react-router-dom';
import * as api from '../api.js';
import { useAuth } from '../auth.jsx';
import { syncClock } from '../clock.js';
import { messageFor } from '../errors.js';
import { availabilityLabel, formatEventDate, placeLabel } from '../format.js';
import { usePageTitle, usePolling } from '../hooks.js';
import Notice from '../components/Notice.jsx';
import StatusBadge from '../components/StatusBadge.jsx';

const POLL_MS = 10000;

function EventRow({ event }) {
  const soldOut = event.available <= 0;
  return (
    <li className="event-row">
      <div>
        <h2><Link to={`/events/${event.id}`}>{event.name}</Link></h2>
        <p className="event-meta">
          <span>{formatEventDate(event.startsAt)}</span>
          <span>{placeLabel(event)}</span>
        </p>
      </div>
      <div className="event-side">
        <p className="availability">
          {soldOut ? <StatusBadge status="SOLD_OUT" /> : availabilityLabel(event)}
        </p>
        <Link
          className={soldOut ? 'btn btn-secondary' : 'btn btn-primary'}
          to={`/events/${event.id}`}
          aria-label={`${soldOut ? 'View' : 'Book seats for'} ${event.name}`}
        >
          {soldOut ? 'View event' : 'Book seats'}
        </Link>
      </div>
    </li>
  );
}

export default function EventsPage() {
  usePageTitle('Events');
  const { user } = useAuth();
  const [events, setEvents] = useState(null);
  const [error, setError] = useState(null);

  const refresh = useCallback(async () => {
    try {
      const list = await api.listEvents();
      syncClock(list.serverTime);
      setEvents(list.events);
      setError(null);
    } catch (err) {
      setError(messageFor(err));
    }
  }, []);

  usePolling(refresh, POLL_MS);

  return (
    <section aria-labelledby="events-title">
      <div className="page-head">
        <div>
          <h1 id="events-title">Events</h1>
          <p className="muted">Seat counts update every 10 seconds.</p>
        </div>
        {user?.role === 'ORGANISER' && <Link className="btn btn-secondary" to="/organiser">Create an event</Link>}
      </div>

      {error && (
        <Notice kind="error" action={<button type="button" className="btn btn-secondary btn-small" onClick={refresh}>Try again</button>}>
          Could not load events. {error}
        </Notice>
      )}

      {events === null && !error && (
        <div aria-busy="true" aria-label="Loading events" className="stack">
          <div className="skeleton" />
          <div className="skeleton" />
          <div className="skeleton" />
        </div>
      )}

      {events && events.length === 0 && (
        <div className="empty">
          <h2>No events yet</h2>
          <p className="muted">
            {user?.role === 'ORGANISER' ? 'Create the first event from your organiser dashboard.' : 'New events will appear here when organisers publish them.'}
          </p>
          {user?.role === 'ORGANISER' && <div className="actions"><Link className="btn btn-primary" to="/organiser">Create an event</Link></div>}
        </div>
      )}

      {events && events.length > 0 && (
        <ul className="event-list">
          {events.map((event) => <EventRow key={event.id} event={event} />)}
        </ul>
      )}
    </section>
  );
}
