import { useCallback, useState } from 'react';
import * as api from '../api.js';
import { formatDateTime, seats, syncClock } from '../clock.js';
import { usePolling } from '../hooks.js';
import HoldPanel from '../components/HoldPanel.jsx';
import Notice from '../components/Notice.jsx';

const STATUS_LABEL = {
  HELD: 'On hold',
  EXPIRED: 'Expired',
  CANCELLED: 'Cancelled',
  CONFIRMED: 'Confirmed',
};

function BookingRow({ booking, onChanged }) {
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState(null);

  const onCancel = async () => {
    if (!window.confirm(`Cancel booking #${booking.id} for ${seats(booking.quantity)} at ${booking.eventName}?`)) return;
    setBusy(true);
    setError(null);
    try {
      const result = await api.cancelBooking(booking.id);
      onChanged({
        kind: 'info',
        text: result.seatsReleased > 0
          ? `Booking #${booking.id} cancelled. ${seats(result.seatsReleased)} released.`
          : `Booking #${booking.id} was already cancelled.`,
      });
    } catch (err) {
      setError(err.message);
    } finally {
      setBusy(false);
    }
  };

  return (
    <tr>
      <td data-label="Booking">#{booking.id}</td>
      <td data-label="Event">{booking.eventName}</td>
      <td data-label="Seats">{booking.quantity}</td>
      <td data-label="Status">
        <span className={`status status-${booking.status.toLowerCase()}`}>{STATUS_LABEL[booking.status]}</span>
      </td>
      <td data-label="Booked">{formatDateTime(booking.createdAt)}</td>
      <td data-label="Action">
        {booking.status === 'CONFIRMED' ? (
          <button type="button" className="btn btn-secondary btn-small" onClick={onCancel} disabled={busy}>
            {busy ? 'Cancelling...' : 'Cancel booking'}
          </button>
        ) : (
          <span className="muted">None</span>
        )}
        {error && <Notice kind="error">{error}</Notice>}
      </td>
    </tr>
  );
}

export default function MyBookingsPage() {
  const [data, setData] = useState(null);
  const [loadError, setLoadError] = useState(null);
  const [notice, setNotice] = useState(null);

  const refresh = useCallback(async () => {
    try {
      const mine = await api.myBookings();
      syncClock(mine.serverTime);
      setData(mine);
      setLoadError(null);
    } catch (err) {
      setLoadError(err.message);
    }
  }, []);

  usePolling(refresh, 10000);

  const onChanged = useCallback((next) => {
    if (next) setNotice(next);
    refresh();
  }, [refresh]);

  const active = data ? data.holds.filter((h) => h.status === 'HELD') : [];
  const pastHolds = data ? data.holds.filter((h) => h.status !== 'HELD') : [];

  return (
    <section aria-labelledby="mine-title">
      <h1 id="mine-title">My bookings</h1>
      {notice && <Notice kind={notice.kind} onDismiss={() => setNotice(null)}>{notice.text}</Notice>}
      {loadError && <Notice kind="error">Could not load your bookings: {loadError}</Notice>}
      {!data && !loadError && <p className="muted">Loading...</p>}

      {data && (
        <>
          <h2>Active holds</h2>
          {active.length === 0 ? (
            <p className="muted">No active holds.</p>
          ) : (
            <ul className="hold-list">
              {active.map((hold) => (
                <li key={hold.id} className="card">
                  <p className="hold-event">{hold.eventName}</p>
                  <HoldPanel hold={hold} onChanged={onChanged} />
                </li>
              ))}
            </ul>
          )}

          <h2>Bookings</h2>
          {data.bookings.length === 0 ? (
            <p className="muted">No bookings yet.</p>
          ) : (
            <div className="table-wrap">
            <table className="table">
              <thead>
                <tr>
                  <th scope="col">Booking</th>
                  <th scope="col">Event</th>
                  <th scope="col">Seats</th>
                  <th scope="col">Status</th>
                  <th scope="col">Booked</th>
                  <th scope="col">Action</th>
                </tr>
              </thead>
              <tbody>
                {data.bookings.map((b) => <BookingRow key={b.id} booking={b} onChanged={onChanged} />)}
              </tbody>
            </table>
            </div>
          )}

          {pastHolds.length > 0 && (
            <>
              <h2>Past holds</h2>
              <div className="table-wrap">
            <table className="table">
                <thead>
                  <tr>
                    <th scope="col">Hold</th>
                    <th scope="col">Event</th>
                    <th scope="col">Seats</th>
                    <th scope="col">Status</th>
                    <th scope="col">Held</th>
                  </tr>
                </thead>
                <tbody>
                  {pastHolds.map((h) => (
                    <tr key={h.id}>
                      <td data-label="Hold">#{h.id}</td>
                      <td data-label="Event">{h.eventName}</td>
                      <td data-label="Seats">{h.quantity}</td>
                      <td data-label="Status">
                        <span className={`status status-${h.status.toLowerCase()}`}>{STATUS_LABEL[h.status]}</span>
                      </td>
                      <td data-label="Held">{formatDateTime(h.createdAt)}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
            </>
          )}
        </>
      )}
    </section>
  );
}
