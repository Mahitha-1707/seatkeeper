import { useCallback, useEffect, useRef, useState } from 'react';
import { Link, useLocation } from 'react-router-dom';
import * as api from '../api.js';
import { formatDateTime, formatEventDate, rupees } from '../format.js';
import { usePolling } from '../hooks.js';

const POLL_MS = 30000;

function when(iso) {
  return iso ? formatEventDate(iso) : 'to be announced';
}

/** One changed field in plain words. Times are shown in the reader's own time zone. */
function describe(change) {
  const { field, from, to } = change;
  switch (field) {
    case 'name':
      return `Renamed from "${from}".`;
    case 'startsAt':
      return `Start time changed to ${when(to)} (was ${when(from)}).`;
    case 'endsAt':
      return to ? `End time is now ${when(to)}${from ? ` (was ${when(from)})` : ''}.` : 'The end time was removed.';
    case 'venue':
      return to ? `Venue changed to ${to}${from ? ` (was ${from})` : ''}.` : 'The venue was removed.';
    case 'online':
      return to === 'true' ? 'It is now also online.' : 'It is no longer online.';
    case 'price':
      return `Price changed to ${Number(to) ? `${rupees(to)} per seat` : 'free'} (was ${Number(from) ? rupees(from) : 'free'}).`;
    case 'description':
      return 'The description was updated.';
    case 'contactEmail':
      return to ? `Organiser contact email: ${to}.` : 'The contact email was removed.';
    case 'contactPhone':
      return to ? `Organiser contact phone: ${to}.` : 'The contact phone was removed.';
    default:
      return 'Details were updated.';
  }
}

function BellIcon() {
  return (
    <svg viewBox="0 0 24 24" width="22" height="22" aria-hidden="true" focusable="false">
      <path d="M12 3a6 6 0 0 0-6 6v3.6l-1.6 2.7A1 1 0 0 0 5.3 17h13.4a1 1 0 0 0 .9-1.7L18 12.6V9a6 6 0 0 0-6-6Z"
            fill="none" stroke="currentColor" strokeWidth="1.8" strokeLinejoin="round" />
      <path d="M9.5 19.5a2.5 2.5 0 0 0 5 0" fill="none" stroke="currentColor" strokeWidth="1.8" strokeLinecap="round" />
    </svg>
  );
}

/**
 * Attendees only: a bell with the number of unread updates about events they booked. Opening it
 * lists the updates and marks them read.
 */
export default function NotificationBell() {
  const [data, setData] = useState(null);
  const [open, setOpen] = useState(false);
  const [error, setError] = useState(null);
  const ref = useRef(null);
  const location = useLocation();

  const refresh = useCallback(async () => {
    try {
      setData(await api.notifications());
      setError(null);
    } catch {
      setError('Could not load updates. They will load again shortly.');
    }
  }, []);
  usePolling(refresh, POLL_MS);

  useEffect(() => setOpen(false), [location.pathname]);
  useEffect(() => {
    if (!open) return undefined;
    const onDown = (e) => { if (ref.current && !ref.current.contains(e.target)) setOpen(false); };
    const onKey = (e) => {
      if (e.key === 'Escape') {
        setOpen(false);
        ref.current?.querySelector('button')?.focus();
      }
    };
    document.addEventListener('mousedown', onDown);
    document.addEventListener('keydown', onKey);
    return () => {
      document.removeEventListener('mousedown', onDown);
      document.removeEventListener('keydown', onKey);
    };
  }, [open]);

  const unread = data?.unread || 0;

  const toggle = async () => {
    const next = !open;
    setOpen(next);
    if (next && unread > 0) {
      // Show them as unread in this view, then record that they were seen.
      try {
        await api.readAllNotifications();
        setData((d) => (d ? { ...d, unread: 0 } : d));
      } catch {
        // Not fatal: the count stays and they are marked read next time.
      }
    }
  };

  const items = data?.notifications || [];
  return (
    <div className="bell" ref={ref}>
      <button type="button" className="bell-button" aria-expanded={open} aria-controls="bell-panel" onClick={toggle}>
        <BellIcon />
        {unread > 0 && <span className="bell-count" aria-hidden="true">{unread > 9 ? '9+' : unread}</span>}
        <span className="visually-hidden">
          {unread > 0 ? `Updates: ${unread} unread` : 'Updates about your bookings'}
        </span>
      </button>
      {open && (
        <div id="bell-panel" className="bell-panel" role="region" aria-label="Updates about your bookings">
          <p className="bell-title">Updates about your bookings</p>
          {error && <p className="field-error">{error}</p>}
          {!data && !error && <p className="muted small">Loading...</p>}
          {data && items.length === 0 && (
            <p className="muted small">No updates yet. If an organiser changes an event you booked, it appears here.</p>
          )}
          {items.length > 0 && (
            <ul className="bell-list">
              {items.map((n) => (
                <li key={n.id} className={n.read ? '' : 'is-unread'}>
                  <Link to={`/events/${n.eventId}`} className="bell-event">{n.eventName}</Link>
                  <ul className="bell-changes">
                    {(n.changes || []).map((c) => <li key={c.field}>{describe(c)}</li>)}
                  </ul>
                  <span className="muted small">{formatDateTime(n.createdAt)}{n.read ? '' : ' · New'}</span>
                </li>
              ))}
            </ul>
          )}
        </div>
      )}
    </div>
  );
}
