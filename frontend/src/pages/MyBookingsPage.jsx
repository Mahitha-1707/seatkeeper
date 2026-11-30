import { useCallback, useState } from 'react';
import { Link } from 'react-router-dom';
import * as api from '../api.js';
import { serverNow, syncClock } from '../clock.js';
import { messageFor } from '../errors.js';
import { bookingRef, formatDateTime, formatEventDate, seats } from '../format.js';
import { usePageTitle, usePolling } from '../hooks.js';
import ConfirmDialog from '../components/ConfirmDialog.jsx';
import HoldPanel from '../components/HoldPanel.jsx';
import Notice from '../components/Notice.jsx';
import StatusBadge from '../components/StatusBadge.jsx';

function isUpcoming(booking) {
  if (booking.status !== 'CONFIRMED') return false;
  return !booking.startsAt || Date.parse(booking.startsAt) >= serverNow();
}

function BookingsTable({ rows, caption, onCancel }) {
  return (
    <div className="table-wrap">
      <table className="table table-stack">
        <caption className="visually-hidden">{caption}</caption>
        <thead>
          <tr>
            <th scope="col">Reference</th>
            <th scope="col">Event</th>
            <th scope="col">Date</th>
            <th scope="col" className="num">Seats</th>
            <th scope="col">Status</th>
            {onCancel && <th scope="col"><span className="visually-hidden">Actions</span></th>}
          </tr>
        </thead>
        <tbody>
          {rows.map((b) => (
            <tr key={b.id}>
              <td data-label="Reference"><span className="ref">{bookingRef(b.id)}</span></td>
              <td data-label="Event"><Link to={`/events/${b.eventId}`}>{b.eventName}</Link></td>
              <td data-label="Date">{formatEventDate(b.startsAt)}</td>
              <td data-label="Seats" className="num">{b.quantity}</td>
              <td data-label="Status">
                <StatusBadge status={b.status} />
                {b.cancelledAt && <span className="muted small"> {formatDateTime(b.cancelledAt)}</span>}
              </td>
              {onCancel && (
                <td data-label="Actions">
                  <button type="button" className="btn btn-secondary btn-small" onClick={() => onCancel(b)}>
                    Cancel booking<span className="visually-hidden"> {bookingRef(b.id)}</span>
                  </button>
                </td>
              )}
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}

export default function MyBookingsPage() {
  usePageTitle('My bookings');
  const [data, setData] = useState(null);
  const [loadError, setLoadError] = useState(null);
  const [notice, setNotice] = useState(null);
  const [toCancel, setToCancel] = useState(null);
  const [cancelling, setCancelling] = useState(false);

  const refresh = useCallback(async () => {
    try {
      const mine = await api.myBookings();
      syncClock(mine.serverTime);
      setData(mine);
      setLoadError(null);
    } catch (err) {
      setLoadError(messageFor(err));
    }
  }, []);

  usePolling(refresh, 10000);

  const onChanged = useCallback((next) => {
    if (next) setNotice(next);
    refresh();
  }, [refresh]);

  const confirmCancel = async () => {
    setCancelling(true);
    try {
      const result = await api.cancelBooking(toCancel.id);
      setNotice({
        kind: 'info',
        text: result.seatsReleased > 0
          ? `Booking ${bookingRef(toCancel.id)} cancelled. ${seats(result.seatsReleased)} released.`
          : `Booking ${bookingRef(toCancel.id)} was already cancelled.`,
      });
    } catch (err) {
      setNotice({ kind: 'error', text: messageFor(err) });
    } finally {
      setCancelling(false);
      setToCancel(null);
      refresh();
    }
  };

  const active = data ? data.holds.filter((h) => h.status === 'HELD') : [];
  const upcoming = data ? data.bookings.filter(isUpcoming) : [];
  const previous = data ? data.bookings.filter((b) => !isUpcoming(b)) : [];
  const pastHolds = data ? data.holds.filter((h) => h.status === 'EXPIRED' || h.status === 'CANCELLED') : [];
  const nothing = data && data.holds.length === 0 && data.bookings.length === 0;

  return (
    <section aria-labelledby="mine-title">
      <div className="page-head">
        <div>
          <h1 id="mine-title">My bookings</h1>
          <p className="muted">Only you can see your holds and bookings.</p>
        </div>
      </div>

      {notice && (
        <Notice kind={notice.kind} onDismiss={() => setNotice(null)}
                action={notice.recover && <Link className="btn btn-primary btn-small" to={`/events/${notice.recover.eventId}`}>Hold seats again</Link>}>
          {notice.text}
        </Notice>
      )}
      {loadError && (
        <Notice kind="error" action={<button type="button" className="btn btn-secondary btn-small" onClick={refresh}>Try again</button>}>
          Could not load your bookings. {loadError}
        </Notice>
      )}
      {!data && !loadError && <div aria-busy="true" aria-label="Loading bookings" className="stack"><div className="skeleton" /><div className="skeleton" /></div>}

      {nothing && (
        <div className="empty">
          <h2>No bookings yet</h2>
          <p className="muted">Holds and bookings you make will appear here.</p>
          <div className="actions"><Link className="btn btn-primary" to="/events">Browse events</Link></div>
        </div>
      )}

      {data && !nothing && (
        <>
          {active.length > 0 && (
            <div className="section">
              <h2>Active holds</h2>
              <div className="stack">
                {active.map((hold) => <HoldPanel key={hold.id} hold={hold} onChanged={onChanged} />)}
              </div>
            </div>
          )}

          <div className="section">
            <h2>Upcoming bookings</h2>
            {upcoming.length === 0
              ? <p className="muted">No upcoming bookings.</p>
              : <BookingsTable rows={upcoming} caption="Upcoming bookings" onCancel={setToCancel} />}
          </div>

          {previous.length > 0 && (
            <div className="section">
              <h2>Previous bookings</h2>
              <BookingsTable rows={previous} caption="Previous bookings" />
            </div>
          )}

          {pastHolds.length > 0 && (
            <div className="section">
              <h2>Expired and cancelled holds</h2>
              <p className="muted small">Holds that were not confirmed. Their seats went back on sale.</p>
              <div className="table-wrap">
                <table className="table table-stack">
                  <caption className="visually-hidden">Expired and cancelled holds</caption>
                  <thead>
                    <tr>
                      <th scope="col">Hold</th>
                      <th scope="col">Event</th>
                      <th scope="col" className="num">Seats</th>
                      <th scope="col">Status</th>
                      <th scope="col">Held at</th>
                    </tr>
                  </thead>
                  <tbody>
                    {pastHolds.map((h) => (
                      <tr key={h.id}>
                        <td data-label="Hold">#{h.id}</td>
                        <td data-label="Event"><Link to={`/events/${h.eventId}`}>{h.eventName}</Link></td>
                        <td data-label="Seats" className="num">{h.quantity}</td>
                        <td data-label="Status"><StatusBadge status={h.status} /></td>
                        <td data-label="Held at">{formatDateTime(h.createdAt)}</td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            </div>
          )}
        </>
      )}

      <ConfirmDialog
        open={toCancel !== null}
        title="Cancel this booking?"
        confirmLabel="Cancel booking"
        cancelLabel="Keep booking"
        danger
        busy={cancelling}
        onConfirm={confirmCancel}
        onClose={() => !cancelling && setToCancel(null)}
      >
        {toCancel && (
          <p>
            {bookingRef(toCancel.id)}: {seats(toCancel.quantity)} for {toCancel.eventName}. The seats go back on sale and
            this cannot be undone.
          </p>
        )}
      </ConfirmDialog>
    </section>
  );
}
