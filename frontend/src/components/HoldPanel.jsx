import { useEffect, useRef, useState } from 'react';
import * as api from '../api.js';
import { formatRemaining, formatTime, msUntil, seats } from '../clock.js';
import { useTick } from '../hooks.js';
import Notice from './Notice.jsx';

function describeConfirmError(err) {
  switch (err.code) {
    case 'HOLD_EXPIRED':
      return 'This hold expired before it was confirmed. Its seats were released. Hold seats again to book.';
    case 'HOLD_CANCELLED':
      return 'This hold was cancelled, so it cannot be confirmed.';
    case 'HOLD_ALREADY_CONFIRMED':
      return 'This hold is already confirmed. See My bookings.';
    case 'TIMEOUT':
    case 'NETWORK_ERROR':
      return 'We could not confirm whether the booking went through. Press "Try again": it reuses the same request key, so you cannot be booked twice.';
    default:
      return err.message;
  }
}

/**
 * An active hold with its countdown and Confirm / Cancel actions.
 * `onChanged(notice)` is called after any action (or on expiry) so the parent can refresh
 * availability and show a message. notice is { kind, text } or null.
 */
export default function HoldPanel({ hold, onChanged }) {
  useTick(500);
  const [busy, setBusy] = useState(null);
  const [error, setError] = useState(null);
  const [retry, setRetry] = useState(false);
  const notifiedExpiry = useRef(false);

  const remaining = msUntil(hold.expiresAt);
  const expired = remaining <= 0;

  useEffect(() => {
    if (expired && !notifiedExpiry.current) {
      notifiedExpiry.current = true;
      onChanged?.({
        kind: 'warning',
        text: `Your hold on ${seats(hold.quantity)} for ${hold.eventName} expired at ${formatTime(hold.expiresAt)}. The seats were released.`,
      });
    }
  }, [expired, onChanged, hold.quantity, hold.eventName, hold.expiresAt]);

  const onConfirm = async () => {
    setBusy('confirm');
    setError(null);
    try {
      const booking = await api.confirmHold(hold.id);
      onChanged?.({
        kind: 'success',
        text: `Booked ${seats(booking.quantity)} for ${booking.eventName}. Booking #${booking.bookingId}.`,
      });
    } catch (err) {
      setError(describeConfirmError(err));
      setRetry(Boolean(err.retryable));
      if (!err.retryable) onChanged?.({ kind: 'error', text: describeConfirmError(err) });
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
        text: result.seatsReleased > 0
          ? `Hold cancelled. ${seats(result.seatsReleased)} released.`
          : 'This hold was already released.',
      });
    } catch (err) {
      setError(err.message);
    } finally {
      setBusy(null);
    }
  };

  if (expired) {
    return (
      <div className="hold-panel hold-expired">
        <Notice kind="warning">
          Your hold on {seats(hold.quantity)} expired at {formatTime(hold.expiresAt)}. The seats were released.
        </Notice>
      </div>
    );
  }

  const urgent = remaining < 30000;
  return (
    <div className="hold-panel">
      <div className="hold-summary">
        <p>
          <strong>{seats(hold.quantity)} held</strong>
          <span className="muted"> (hold #{hold.id})</span>
        </p>
        <p className={urgent ? 'countdown countdown-urgent' : 'countdown'}>
          <span className="visually-hidden">Time left to confirm: </span>
          <time role="timer" dateTime={hold.expiresAt}>{formatRemaining(remaining)}</time>
          <span aria-hidden="true"> left to confirm</span>
        </p>
      </div>
      <div className="actions">
        <button type="button" className="btn btn-primary" onClick={onConfirm} disabled={busy !== null}>
          {busy === 'confirm' ? 'Confirming...' : retry ? 'Try again' : `Confirm ${seats(hold.quantity)}`}
        </button>
        <button type="button" className="btn btn-secondary" onClick={onCancel} disabled={busy !== null}>
          {busy === 'cancel' ? 'Cancelling...' : 'Cancel hold'}
        </button>
      </div>
      <Notice kind="error">{error}</Notice>
    </div>
  );
}
