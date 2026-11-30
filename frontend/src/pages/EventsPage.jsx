import { useCallback, useEffect, useState } from 'react';
import { Link, useSearchParams } from 'react-router-dom';
import * as api from '../api.js';
import { useAuth } from '../auth.jsx';
import { syncClock } from '../clock.js';
import { messageFor } from '../errors.js';
import { availabilityLabel, formatEventDate, placeLabel } from '../format.js';
import { usePageTitle, usePolling } from '../hooks.js';
import Notice from '../components/Notice.jsx';
import StatusBadge from '../components/StatusBadge.jsx';

const POLL_MS = 10000;
const PAGE_SIZE = 10;

/** yyyy-mm-dd (local date from a date input) to the ISO instant of that local midnight. */
function startOfLocalDay(value, addDays = 0) {
  if (!value) return '';
  const [y, m, d] = value.split('-').map(Number);
  return new Date(y, m - 1, d + addDays).toISOString();
}

function EventRow({ event, organiser }) {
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
        {organiser ? (
          // Organisers browse read-only; booking is for attendee accounts.
          <Link className="btn btn-secondary" to={`/events/${event.id}`}>
            View event<span className="visually-hidden">: {event.name}</span>
          </Link>
        ) : soldOut ? (
          // No seats left: the booking action is shown but disabled; the title still opens the event.
          <button type="button" className="btn btn-primary" disabled>
            Book seats<span className="visually-hidden">: {event.name} is sold out</span>
          </button>
        ) : (
          <Link className="btn btn-primary" to={`/events/${event.id}`}>
            Book seats<span className="visually-hidden">: {event.name}</span>
          </Link>
        )}
      </div>
    </li>
  );
}

export default function EventsPage() {
  usePageTitle('Events');
  const { user } = useAuth();
  const [params, setParams] = useSearchParams();
  const q = params.get('q') || '';
  const from = params.get('from') || '';
  const to = params.get('to') || '';
  const page = Math.max(0, parseInt(params.get('page') || '0', 10) || 0);

  const [draft, setDraft] = useState({ q, from, to });
  const [data, setData] = useState(null);
  const [error, setError] = useState(null);
  const [filterError, setFilterError] = useState(null);

  useEffect(() => setDraft({ q, from, to }), [q, from, to]);

  const refresh = useCallback(async () => {
    try {
      const list = await api.listEvents({
        q, from: startOfLocalDay(from), to: startOfLocalDay(to, 1), page, size: PAGE_SIZE,
      });
      syncClock(list.serverTime);
      setData(list);
      setError(null);
    } catch (err) {
      setError(messageFor(err));
    }
  }, [q, from, to, page]);

  useEffect(() => { refresh(); }, [refresh]);
  usePolling(refresh, POLL_MS);

  const apply = (e) => {
    e.preventDefault();
    if (draft.from && draft.to && draft.to < draft.from) {
      setFilterError('The end date must be on or after the start date.');
      return;
    }
    setFilterError(null);
    const next = {};
    if (draft.q.trim()) next.q = draft.q.trim();
    if (draft.from) next.from = draft.from;
    if (draft.to) next.to = draft.to;
    setParams(next);
  };

  const clear = () => {
    setFilterError(null);
    setParams({});
  };

  const goTo = (p) => {
    const next = Object.fromEntries(params.entries());
    if (p > 0) next.page = String(p);
    else delete next.page;
    setParams(next);
  };

  const filtered = Boolean(q || from || to);
  const total = data ? data.total : 0;
  const firstShown = total === 0 ? 0 : page * PAGE_SIZE + 1;
  const lastShown = Math.min(total, (page + 1) * PAGE_SIZE);
  const lastPage = Math.max(0, Math.ceil(total / PAGE_SIZE) - 1);

  return (
    <section aria-labelledby="events-title">
      <div className="page-head">
        <div>
          <h1 id="events-title">Events</h1>
          <p className="muted">Seat counts update every 10 seconds and when you return to this tab.</p>
        </div>
        {user?.role === 'ORGANISER' && <Link className="btn btn-secondary" to="/organiser">Create an event</Link>}
      </div>

      <form className="card-plain filters" role="search" aria-label="Find events" onSubmit={apply}>
        <div className="field filter-search">
          <label htmlFor="f-q">Search</label>
          <input id="f-q" type="search" maxLength={100} placeholder="Event name or venue"
                 value={draft.q} onChange={(e) => setDraft({ ...draft, q: e.target.value })} />
        </div>
        <div className="field">
          <label htmlFor="f-from">From</label>
          <input id="f-from" type="date" value={draft.from} onChange={(e) => setDraft({ ...draft, from: e.target.value })} />
        </div>
        <div className="field">
          <label htmlFor="f-to">To</label>
          <input id="f-to" type="date" value={draft.to}
                 aria-invalid={filterError ? 'true' : undefined} aria-describedby={filterError ? 'f-error' : undefined}
                 onChange={(e) => setDraft({ ...draft, to: e.target.value })} />
        </div>
        <div className="actions filter-actions">
          <button type="submit" className="btn btn-primary">Apply</button>
          {filtered && <button type="button" className="btn btn-secondary" onClick={clear}>Clear</button>}
        </div>
        {filterError && <p id="f-error" className="field-error filter-error">{filterError}</p>}
      </form>

      {error && (
        <Notice kind="error" action={<button type="button" className="btn btn-secondary btn-small" onClick={refresh}>Try again</button>}>
          Could not load events. {error}
        </Notice>
      )}

      {data === null && !error && (
        <div aria-busy="true" aria-label="Loading events" className="stack section">
          <div className="skeleton" />
          <div className="skeleton" />
          <div className="skeleton" />
        </div>
      )}

      {data && (
        <p className="muted small results-count" role="status">
          {total === 0 ? 'No events found.' : `Showing ${firstShown} to ${lastShown} of ${total} ${total === 1 ? 'event' : 'events'}.`}
        </p>
      )}

      {data && total === 0 && (
        <div className="empty">
          <h2>{filtered ? 'No events match these filters' : 'No events yet'}</h2>
          <p className="muted">
            {filtered
              ? 'Try a different search or date range.'
              : user?.role === 'ORGANISER' ? 'Create and publish the first event from your organiser dashboard.' : 'New events appear here when organisers publish them.'}
          </p>
          <div className="actions">
            {filtered && <button type="button" className="btn btn-secondary" onClick={clear}>Clear filters</button>}
            {!filtered && user?.role === 'ORGANISER' && <Link className="btn btn-primary" to="/organiser">Create an event</Link>}
          </div>
        </div>
      )}

      {data && data.events.length > 0 && (
        <ul className="event-list">
          {data.events.map((event) => <EventRow key={event.id} event={event} organiser={user?.role === 'ORGANISER'} />)}
        </ul>
      )}

      {data && total > PAGE_SIZE && (
        <nav className="pagination" aria-label="Event pages">
          <button type="button" className="btn btn-secondary" disabled={page === 0} onClick={() => goTo(page - 1)}>
            Previous
          </button>
          <span className="muted">Page {page + 1} of {lastPage + 1}</span>
          <button type="button" className="btn btn-secondary" disabled={page >= lastPage} onClick={() => goTo(page + 1)}>
            Next
          </button>
        </nav>
      )}
    </section>
  );
}
