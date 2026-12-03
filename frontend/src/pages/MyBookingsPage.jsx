import { useCallback, useState } from 'react';
import { Link } from 'react-router-dom';
import * as api from '../api.js';
import { serverNow, syncClock } from '../clock.js';
import { messageFor } from '../errors.js';
import { bookingRef, formatDateTime, formatEventDate, seats } from '../format.js';
import { usePageTitle, usePolling } from '../hooks.js';
import ConfirmDialog from '../components/ConfirmDialog.jsx';
import Notice from '../components/Notice.jsx';
import Poster from '../components/Poster.jsx';
import StatusBadge from '../components/StatusBadge.jsx';
import { BookedTicket, DownloadTicketButton, HoldTicket } from '../components/Ticket.jsx';

/**
 * UPCOMING, ONGOING or COMPLETED, from the server (worked out from the event's real times).
 * Older API versions send no phase; then the start time decides upcoming or past.
 */
function phaseFor(booking, details) {
  const phase = details[String(booking.eventId)]?.phase;
  if (phase) return phase;
  return !booking.startsAt || Date.parse(booking.startsAt) >= serverNow() ? 'UPCOMING' : 'COMPLETED';
}

/** Quiet history row: small poster, event, what happened, when. Status is always written out. */
function HistoryRow({ event, title, status, detail, quantity, action }) {
  return (
    <li className="history-row">
      <div className="history-thumb"><Poster event={event} /></div>
      <div className="history-main">
        <Link to={`/events/${event.id}`} className="history-title">{title}</Link>
        <span className="muted small">{detail}</span>
      </div>
      <span className="history-qty">{seats(quantity)}</span>
      <StatusBadge status={status} />
      {action && <div className="history-action">{action}</div>}
    </li>
  );
}

export default function MyBookingsPage() {
  usePageTitle('My bookings');
  const [data, setData] = useState(null);
  const [loadError, setLoadError] = useState(null);
  const [notice, setNotice] = useState(null);
  const [toCancel, setToCancel] = useState(null);
  const [cancelling, setCancelling] = useState(false);
  const [justBooked, setJustBooked] = useState(null);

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

  const onConfirmed = useCallback((booking) => {
    setJustBooked(booking.bookingId);
    setNotice({ kind: 'success', text: `Booking confirmed: ${seats(booking.quantity)} for ${booking.eventName}. Reference ${bookingRef(booking.bookingId)}.` });
    refresh();
  }, [refresh]);

  const confirmCancel = async () => {
    setCancelling(true);
    try {
      const result = await api.cancelBooking(toCancel.id);
      setNotice({
        kind: 'info',
        text: result.seatsReleased > 0
          ? `Booking ${bookingRef(toCancel.id)} for ${toCancel.eventName} cancelled. ${seats(result.seatsReleased)} went back on sale.`
          : `Booking ${bookingRef(toCancel.id)} was already cancelled.`,
      });
      setToCancel(null);
    } catch (err) {
      // Keep the dialog's context out of the way but say exactly which booking failed.
      setNotice({ kind: 'error', text: `Could not cancel ${bookingRef(toCancel.id)} for ${toCancel.eventName}. ${messageFor(err)}` });
      setToCancel(null);
    } finally {
      setCancelling(false);
      refresh();
    }
  };

  // Display details (poster, date, place) for each event; older API versions send none.
  const details = data?.events || {};
  const eventFor = (row) => ({ id: row.eventId, name: row.eventName, startsAt: row.startsAt, ...details[String(row.eventId)] });

  const active = data ? data.holds.filter((h) => h.status === 'HELD') : [];
  const confirmed = data ? data.bookings.filter((b) => b.status === 'CONFIRMED') : [];
  const upcoming = confirmed.filter((b) => phaseFor(b, details) === 'UPCOMING');
  const ongoing = confirmed.filter((b) => phaseFor(b, details) === 'ONGOING');
  const completed = confirmed.filter((b) => phaseFor(b, details) === 'COMPLETED');
  const previous = data ? data.bookings.filter((b) => b.status !== 'CONFIRMED') : [];
  const pastHolds = data ? data.holds.filter((h) => h.status === 'EXPIRED' || h.status === 'CANCELLED') : [];
  const nothing = data && data.holds.length === 0 && data.bookings.length === 0;

  return (
    <section aria-labelledby="mine-title">
      <header className="page-head">
        <div>
          <h1 id="mine-title" className="display">My bookings</h1>
          <p className="muted">Your holds and bookings. Only you can see them.</p>
        </div>
      </header>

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
      {!data && !loadError && (
        <div aria-busy="true" aria-label="Loading bookings" className="ticket-grid">
          <div className="skeleton skeleton-ticket" /><div className="skeleton skeleton-ticket" />
        </div>
      )}

      {nothing && (
        <div className="empty">
          <h2>No bookings yet</h2>
          <p className="muted">Seats you hold or book will appear here.</p>
          <div className="actions"><Link className="btn btn-primary" to="/events">Explore events</Link></div>
        </div>
      )}

      {data && !nothing && (
        <>
          {active.length > 0 && (
            <div className="section">
              <h2>On hold now</h2>
              <div className="ticket-grid">
                {active.map((hold) => (
                  <HoldTicket key={hold.id} hold={hold} event={eventFor(hold)} compact onChanged={onChanged} onConfirmed={onConfirmed} />
                ))}
              </div>
            </div>
          )}

          <div className="section">
            <h2>Upcoming bookings</h2>
            {upcoming.length === 0 ? (
              <p className="muted">No upcoming bookings. <Link to="/events">Explore events</Link></p>
            ) : (
              <div className="ticket-grid">
                {upcoming.map((b) => (
                  <BookedTicket key={b.id} booking={b} event={eventFor(b)} compact animate={b.id === justBooked}>
                    <div className="ticket-actions">
                      <DownloadTicketButton booking={b} eventName={b.eventName} onResult={setNotice} />
                      {b.checkedInAt ? (
                        <p className="ticket-instruction">Checked in at the entrance on {formatDateTime(b.checkedInAt)}.</p>
                      ) : (
                        <button type="button" className="btn btn-secondary btn-block" onClick={() => setToCancel(b)}>
                          Cancel booking<span className="visually-hidden"> {bookingRef(b.id)}, {b.eventName}</span>
                        </button>
                      )}
                    </div>
                  </BookedTicket>
                ))}
              </div>
            )}
          </div>

          {ongoing.length > 0 && (
            <div className="section">
              <h2>Happening now</h2>
              <p className="muted small">These events have started. Show your ticket&rsquo;s QR code at the entrance.</p>
              <div className="ticket-grid">
                {ongoing.map((b) => (
                  <BookedTicket key={b.id} booking={b} event={eventFor(b)} compact>
                    <div className="ticket-actions">
                      <DownloadTicketButton booking={b} eventName={b.eventName} onResult={setNotice} />
                      {b.checkedInAt && (
                        <p className="ticket-instruction">Checked in at the entrance on {formatDateTime(b.checkedInAt)}.</p>
                      )}
                    </div>
                  </BookedTicket>
                ))}
              </div>
            </div>
          )}

          {completed.length > 0 && (
            <div className="section">
              <h2>Completed events</h2>
              <p className="muted small">Events you booked that have ended. Your tickets stay here for your records.</p>
              <ul className="history">
                {completed.map((b) => (
                  <HistoryRow key={`c${b.id}`} event={eventFor(b)} title={b.eventName} quantity={b.quantity} status="COMPLETED"
                              detail={`${bookingRef(b.id)} · ${formatEventDate(b.startsAt)}${b.checkedInAt ? ' · checked in' : ''}`}
                              action={<DownloadTicketButton booking={b} eventName={b.eventName} onResult={setNotice}
                                                            className="btn btn-secondary btn-small" />} />
                ))}
              </ul>
            </div>
          )}

          {(previous.length > 0 || pastHolds.length > 0) && (
            <div className="section">
              <h2>History</h2>
              <p className="muted small">Cancelled bookings, and holds that were not confirmed. Their seats went back on sale.</p>
              <ul className="history">
                {previous.map((b) => (
                  <HistoryRow key={`b${b.id}`} event={eventFor(b)} title={b.eventName} quantity={b.quantity}
                              status={b.status}
                              detail={`${bookingRef(b.id)} · ${b.status === 'CANCELLED' && b.cancelledAt ? `cancelled ${formatDateTime(b.cancelledAt)}` : formatEventDate(b.startsAt)}`} />
                ))}
                {pastHolds.map((h) => (
                  <HistoryRow key={`h${h.id}`} event={eventFor(h)} title={h.eventName} quantity={h.quantity}
                              status={h.status} detail={`Hold made ${formatDateTime(h.createdAt)}`} />
                ))}
              </ul>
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
            {bookingRef(toCancel.id)}: {seats(toCancel.quantity)} for {toCancel.eventName}. The seats go back on sale
            and this cannot be undone.
          </p>
        )}
      </ConfirmDialog>
    </section>
  );
}
