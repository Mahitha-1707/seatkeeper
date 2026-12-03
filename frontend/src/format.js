// Display helpers. Countdowns use the server clock (see clock.js), never the device clock alone.
import { serverNow } from './clock.js';

/** The event has started (by the server clock). */
export function eventStarted(event) {
  return Boolean(event && event.startsAt) && Date.parse(event.startsAt) <= serverNow();
}

/**
 * Booking closes when the organiser closes it or when the event starts. The server enforces
 * both; this only drives the display.
 */
export function bookingClosed(event) {
  return Boolean(event && event.bookingClosedAt) || eventStarted(event)
    || Boolean(event && event.phase && event.phase !== 'UPCOMING');
}

/** Phases from the server (UPCOMING, ONGOING, COMPLETED), worked out from the event's real times. */
export const PHASES = [
  { value: 'UPCOMING', label: 'Upcoming', short: 'upcoming' },
  { value: 'ONGOING', label: 'Ongoing', short: 'ongoing' },
  { value: 'COMPLETED', label: 'Completed', short: 'completed' },
];

export function phaseLabel(phase) {
  return PHASES.find((p) => p.value === phase)?.label || 'Upcoming';
}

export function seats(n) {
  return `${n} ${n === 1 ? 'seat' : 'seats'}`;
}

/** Indian rupees, with Indian digit grouping: 1,000 and 1,00,000. */
export function rupees(n) {
  return `₹${Number(n).toLocaleString('en-IN')}`;
}

/** "₹500 per seat, pay at the venue" or "Free". Nothing is ever charged online. */
export function priceLabel(event) {
  return event.price > 0 ? `${rupees(event.price)} per seat, pay at the venue` : 'Free';
}

/** "₹1,000 at the venue" for a number of seats; empty for a free event. */
export function amountDue(event, quantity) {
  return event?.price > 0 ? `${rupees(event.price * quantity)} at the venue` : '';
}

/** Readable booking reference derived from the booking id, e.g. SK-000042. */
export function bookingRef(id) {
  return `SK-${String(id).padStart(6, '0')}`;
}

export function formatEventDate(iso) {
  if (!iso) return 'Date to be announced';
  return new Date(iso).toLocaleString(undefined, {
    weekday: 'short', day: 'numeric', month: 'short', year: 'numeric', hour: 'numeric', minute: '2-digit',
  });
}

export function formatDateTime(iso) {
  return new Date(iso).toLocaleString(undefined, {
    day: 'numeric', month: 'short', year: 'numeric', hour: 'numeric', minute: '2-digit',
  });
}

export function formatTime(iso) {
  return new Date(iso).toLocaleTimeString(undefined, { hour: 'numeric', minute: '2-digit' });
}

/** "01:42" */
export function formatCountdown(ms) {
  const total = Math.max(0, Math.ceil(ms / 1000));
  const m = String(Math.floor(total / 60)).padStart(2, '0');
  const s = String(total % 60).padStart(2, '0');
  return `${m}:${s}`;
}

export function placeLabel(event) {
  if (event.online && event.venue) return `Online and ${event.venue}`;
  if (event.online) return 'Online';
  return event.venue || 'Venue to be announced';
}

export function availabilityLabel(event) {
  if (event.available <= 0) return 'Sold out';
  return `${event.available} of ${event.capacity} seats left`;
}
