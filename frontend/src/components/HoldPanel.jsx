import { useEffect, useRef, useState } from 'react';
import * as api from '../api.js';
import { msUntil } from '../clock.js';
import { messageFor } from '../errors.js';
import { bookingRef, formatCountdown, formatTime, seats } from '../format.js';
import { useTick } from '../hooks.js';
import StatusBadge from './StatusBadge.jsx';

// Screen readers hear these milestones once each, never the per-second timer.
const MILESTONES = [60, 30, 10];

/**
 * An active hold: server-clock countdown, Confirm and Cancel. Never reports a booking
 * until the server has committed it. `onChanged(notice)` lets the parent refresh and
 * show the outcome; notice is { kind, text } or null.
 */
export default function HoldPanel({ hold, onChanged }) {
  useTick(500);
  const [busy, setBusy] = useState(null);
  const [error, setError] = useState(null);
  const [retryable, setRetryable] = useState(false);
  const [announcement, setAnnouncement] = useState('');
  const announced = useRef(new Set());
  const expiredNotified = useRef(false);

  const remaining = msUntil(hold.expiresAt);
  const expired = remaining <= 0;
  const secondsLeft = Math.ceil(remaining / 1000);

  useEffect(() => {
    for (const m of MILESTONES) {
      if (secondsLeft <= m && secondsLeft > 0 && !announced.current.has(m)) {
        MILESTONES.filter((x) => x >= m).forEach((x) => announced.current.add(x));
        setAnnouncement(m === 60 ? 'One minute left to confirm your hold.' : `${m} seconds left to confirm your hold.`);
        break;
      }
    }
  }, [secondsLeft]);

  useEffect(() => {
    if (expired && !expiredNotified.current) {
      expiredNotified.current = true;
      onChanged?.({
        kind: 'warning',
        text: `Your hold on ${seats(hold.quantity)} expired at ${formatTime(hold.expiresAt)}, so the seats were released. Hold seats again to book.`,
        recover: { eventId: hold.eventId },
      });
    }
  }, [expired, hold.eventId, hold.expiresAt, hold.quantity, onChanged]);

  const onConfirm = async () => {
    setBusy('confirm');
    setError(null);
    try {
      const booking = await api.confirmHold(hold.id);
      onChanged?.({
        kind: 'success',
        text: `Booking confirmed: ${seats(booking.quantity)} for ${booking.eventName}. Reference ${bookingRef(booking.bookingId)}.`,
      });
    } catch (err) {
      if (err.retryable) {
        setRetryable(true);
        setError('We could not confirm whether the booking went through. Press Try again: it repeats the same request, so you cannot be booked twice.');
      } else {
        onChanged?.({ kind: 'error', text: messageFor(err) });
      }
    } finally {
      setBusy(null);
    }
  };

  const onCancel = async () => {
    setBusy('cancel');
    setError(null);
    try {
      const result = await api.cancelHold(hold.id);
      onChanged?.({
        kind: 'info',
        text: result.seatsReleased > 0 ? `Hold cancelled. ${seats(result.seatsReleased)} released.` : 'This hold was already released.',
      });
    } catch (err) {
      setError(messageFor(err));
    } finally {
      setBusy(null);
    }
  };

  if (expired) return null;

  return (
    <section className="hold-box stack" aria-label={`Your hold on ${seats(hold.quantity)}`}>
      <div className="hold-head">
        <StatusBadge status="HELD" />
        <span className="muted small event-name">{hold.eventName}</span>
      </div>
      <dl className="hold-stats">
        <div className="hold-stat">
          <dt>Seats</dt>
          <dd className="hold-timer">{hold.quantity}</dd>
        </div>
        <div className="hold-stat">
          <dt>Time left</dt>
          <dd className={secondsLeft <= 30 ? 'hold-timer hold-timer-urgent' : 'hold-timer'}>
            <time dateTime={hold.expiresAt}>{formatCountdown(remaining)}</time>
            {secondsLeft <= 30 && <span className="visually-hidden"> (almost out of time)</span>}
          </dd>
        </div>
      </dl>
      <p className="hint">Confirm before the timer ends or the seats go back on sale.</p>
      <p className="visually-hidden" aria-live="polite">{announcement}</p>
      <div className="hold-actions">
        <button type="button" className="btn btn-primary" onClick={onConfirm} disabled={busy !== null} aria-busy={busy === 'confirm' || undefined}>
          {busy === 'confirm' ? 'Confirming...' : retryable ? 'Try again' : 'Confirm booking'}
          {busy === null && !retryable && <span className="visually-hidden">: {seats(hold.quantity)}</span>}
        </button>
        <button type="button" className="btn btn-secondary" onClick={onCancel} disabled={busy !== null} aria-busy={busy === 'cancel' || undefined}>
          {busy === 'cancel' ? 'Cancelling...' : 'Cancel hold'}
        </button>
      </div>
      {error && <p className="field-error" role="alert">{error}</p>}
    </section>
  );
}
