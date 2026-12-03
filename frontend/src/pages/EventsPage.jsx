import { useCallback, useEffect, useState } from 'react';
import { Link, useSearchParams } from 'react-router-dom';
import * as api from '../api.js';
import { useAuth } from '../auth.jsx';
import { syncClock } from '../clock.js';
import { messageFor } from '../errors.js';
import { bookingClosed, formatEventDate, PHASES, placeLabel, priceLabel } from '../format.js';
import { usePageTitle, usePolling } from '../hooks.js';
import Notice from '../components/Notice.jsx';
import Poster, { categoryLabel, posterAccent } from '../components/Poster.jsx';

const POLL_MS = 10000;
// Nine fills three rows of three on wide screens.
const PAGE_SIZE = 9;

/** yyyy-mm-dd (local date from a date input) to the ISO instant of that local midnight. */
function startOfLocalDay(value, addDays = 0) {
  if (!value) return '';
  const [y, m, d] = value.split('-').map(Number);
  return new Date(y, m - 1, d + addDays).toISOString();
}

function availabilityText(event) {
  if (event.phase === 'ONGOING') return 'Happening now: booking closed';
  if (event.phase === 'COMPLETED') return 'Event ended';
  if (bookingClosed(event)) return 'Booking closed';
  if (event.available <= 0) return 'Sold out';
  return `${event.available} ${event.available === 1 ? 'seat' : 'seats'} available`;
}

function EventCard({ event }) {
  const soldOut = event.available <= 0 || bookingClosed(event);
  const category = categoryLabel(event.category);
  const titleId = `event-${event.id}-title`;
  return (
    <li className="event-card" style={{ '--accent': posterAccent(event) }}>
      <article aria-labelledby={titleId}>
        <div className="event-card-art">
          <Poster event={event} />
          {category && <span className="event-card-tag">{category}</span>}
          {event.phase === 'ONGOING' && <span className="event-card-phase is-ongoing">Ongoing</span>}
          {event.phase === 'COMPLETED' && <span className="event-card-phase is-completed">Completed</span>}
        </div>
        <div className="event-card-body">
          <h2 id={titleId} className="event-card-title">
            <Link to={`/events/${event.id}`} className="event-card-link">{event.name}</Link>
          </h2>
          <p className="event-card-meta">
            <span>{formatEventDate(event.startsAt)}</span>
            <span>{placeLabel(event)}</span>
            <span className="event-card-price">{priceLabel(event)}</span>
          </p>
          <div className="event-card-foot">
            <p className={`event-card-seats${soldOut ? ' is-out' : event.available <= 5 ? ' is-low' : ''}`}>
              {availabilityText(event)}
            </p>
            <span className={`btn ${event.phase === 'UPCOMING' || !event.phase ? 'btn-primary' : 'btn-secondary'} btn-small event-card-cta`}
                  aria-hidden="true">{event.phase === 'UPCOMING' || !event.phase ? 'View event' : 'View details'}</span>
          </div>
        </div>
      </article>
    </li>
  );
}

function SkeletonCards() {
  return (
    <ul className="event-grid" aria-busy="true" aria-label="Loading events">
      {[0, 1, 2].map((i) => (
        <li key={i} className="event-card event-card-skeleton">
          <div className="event-card-art" />
          <div className="event-card-body"><div className="skeleton-line" /><div className="skeleton-line short" /></div>
        </li>
      ))}
    </ul>
  );
}

/** Small neutral illustration for empty states: three blank tickets. */
function EmptyArt() {
  return (
    <svg className="empty-art" viewBox="0 0 120 64" aria-hidden="true" focusable="false">
      <rect x="6" y="18" width="52" height="34" rx="5" fill="#1B2941" transform="rotate(-8 32 35)" />
      <rect x="34" y="12" width="52" height="34" rx="5" fill="#26375A" />
      <rect x="62" y="20" width="52" height="34" rx="5" fill="#1B2941" transform="rotate(7 88 37)" />
      <line x1="72" y1="13" x2="72" y2="45" stroke="#FFC64A" strokeWidth="2" strokeDasharray="3 3" />
    </svg>
  );
}

export default function EventsPage() {
  usePageTitle('Explore events');
  const { user } = useAuth();
  const organiser = user?.role === 'ORGANISER';
  const [params, setParams] = useSearchParams();
  const q = params.get('q') || '';
  const from = params.get('from') || '';
  const to = params.get('to') || '';
  const page = Math.max(0, parseInt(params.get('page') || '0', 10) || 0);
  // Upcoming, ongoing or completed: from the URL so each tab can be linked and survives a refresh.
  const phaseParam = (params.get('phase') || 'upcoming').toLowerCase();
  const phase = (PHASES.find((p) => p.short === phaseParam) || PHASES[0]).value;

  const [draft, setDraft] = useState({ q, from, to });
  const [data, setData] = useState(null);
  const [error, setError] = useState(null);
  const [filterError, setFilterError] = useState(null);
  // Phones show the date fields only on request; wider screens always show them (CSS).
  const [datesOpen, setDatesOpen] = useState(Boolean(from || to));

  useEffect(() => setDraft({ q, from, to }), [q, from, to]);

  const refresh = useCallback(async () => {
    try {
      const list = await api.listEvents({
        q, from: startOfLocalDay(from), to: startOfLocalDay(to, 1), page, size: PAGE_SIZE, phase,
      });
      syncClock(list.serverTime);
      setData(list);
      setError(null);
    } catch (err) {
      setError(messageFor(err));
    }
  }, [q, from, to, page, phase]);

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
    if (phase !== 'UPCOMING') next.phase = phaseParam;
    if (draft.q.trim()) next.q = draft.q.trim();
    if (draft.from) next.from = draft.from;
    if (draft.to) next.to = draft.to;
    setParams(next);
  };

  const clear = () => {
    setFilterError(null);
    setDraft({ q: '', from: '', to: '' });
    setParams(phase !== 'UPCOMING' ? { phase: phaseParam } : {});
  };

  const choosePhase = (value) => {
    const next = Object.fromEntries(params.entries());
    delete next.page;
    const short = PHASES.find((p) => p.value === value).short;
    if (value === 'UPCOMING') delete next.phase;
    else next.phase = short;
    setParams(next);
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
  const events = data ? data.events : [];
  const searchContext = [q && `"${q}"`, from && `from ${from}`, to && `to ${to}`].filter(Boolean).join(' ');
  const phaseWord = PHASES.find((p) => p.value === phase).short;
  const counts = data?.phaseCounts;

  return (
    <section aria-labelledby="events-title" className="discover">
      <header className="discover-head">
        <div className="discover-copy">
          <h1 id="events-title" className="display">Explore events</h1>
          <p className="muted">
            Workshops, concerts, talks, screenings and more. Book upcoming events; ongoing and completed ones are listed
            for reference. Updated every 10 seconds.
          </p>
        </div>
        {organiser && <Link className="btn btn-secondary" to="/organiser">Create an event</Link>}
        {/* Fragments of the posters listed below, so the header previews the programme. */}
        {!organiser && phase === 'UPCOMING' && events.length >= 3 && (
          <div className="discover-prints" aria-hidden="true">
            {events.slice(0, 3).map((e) => <div key={e.id} className="discover-print"><Poster event={e} /></div>)}
          </div>
        )}
      </header>

      <nav className="phase-tabs" aria-label="Events by status">
        {PHASES.map((p) => (
          <button key={p.value} type="button" className={`phase-tab${phase === p.value ? ' is-active' : ''}`}
                  aria-pressed={phase === p.value} onClick={() => choosePhase(p.value)}>
            {p.label}
            {counts && <span className="phase-count" aria-label={`, ${counts[p.value] ?? 0} events`}>{counts[p.value] ?? 0}</span>}
          </button>
        ))}
      </nav>

      <form className="filters" role="search" aria-label="Find events" onSubmit={apply}>
        <div className="field filter-search">
          <label htmlFor="f-q">Search</label>
          <input id="f-q" type="search" maxLength={100} placeholder="Event name or venue"
                 value={draft.q} onChange={(e) => setDraft({ ...draft, q: e.target.value })} />
        </div>
        <button type="button" className="btn btn-secondary filter-dates-toggle" aria-expanded={datesOpen}
                aria-controls="f-dates" onClick={() => setDatesOpen((v) => !v)}>
          Dates{(from || to) ? ' (set)' : ''}
        </button>
        <div id="f-dates" className={`filter-dates${datesOpen ? ' is-open' : ''}`}>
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
        </div>
        <div className="actions filter-actions">
          <button type="submit" className="btn btn-primary">Search</button>
          {filtered && <button type="button" className="btn btn-secondary" onClick={clear}>Reset</button>}
        </div>
        {filterError && <p id="f-error" className="field-error filter-error">{filterError}</p>}
      </form>

      {error && (
        <Notice kind="error" action={<button type="button" className="btn btn-secondary btn-small" onClick={refresh}>Try again</button>}>
          {data ? 'Could not refresh events; showing the last list we loaded.' : 'Could not load events.'} {error}
        </Notice>
      )}

      {data === null && !error && <SkeletonCards />}

      {data && (
        <p className="results-count" role="status">
          {total === 0
            ? (filtered ? `No ${phaseWord} events match ${searchContext}.` : `No ${phaseWord} events.`)
            : `${filtered ? `Results for ${searchContext}: showing` : 'Showing'} ${firstShown} to ${lastShown} of ${total} ${phaseWord} ${total === 1 ? 'event' : 'events'}.`}
        </p>
      )}

      {data && total === 0 && (
        <div className="empty">
          <EmptyArt />
          <h2>{filtered ? 'No matching events' : `No ${phaseWord} events`}</h2>
          <p className="muted">
            {filtered
              ? 'Try another name, venue or date range, or reset the search.'
              : phase === 'ONGOING' ? 'Nothing is happening right now. Events appear here from their start time until they end.'
                : phase === 'COMPLETED' ? 'Events appear here once their end time has passed.'
                  : organiser ? 'Create and publish the next event from your organiser dashboard.' : 'New events appear here when organisers publish them.'}
          </p>
          <div className="actions">
            {filtered && <button type="button" className="btn btn-primary" onClick={clear}>Reset search</button>}
            {!filtered && organiser && <Link className="btn btn-primary" to="/organiser">Create an event</Link>}
          </div>
        </div>
      )}

      {events.length > 0 && (
        <ul className={`event-grid event-grid-${Math.min(events.length, 3)}`}>
          {events.map((event) => <EventCard key={event.id} event={event} />)}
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
