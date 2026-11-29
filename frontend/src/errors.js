// Maps API error codes to user-facing text. Raw backend messages are never shown directly,
// so an unexpected server response can only ever produce one of these sentences.

const MESSAGES = {
  NETWORK_ERROR: 'We could not reach SeatKeeper. Check your connection and try again.',
  TIMEOUT: 'The server took too long to respond. Please try again.',
  INVALID_CREDENTIALS: 'Email or password is incorrect.',
  EMAIL_TAKEN: 'An account with this email already exists. Log in instead.',
  INVALID_EMAIL: 'Enter a valid email address.',
  INVALID_PASSWORD: 'Password must be 8 to 72 characters.',
  INVALID_NAME: 'Enter a name of 1 to 200 characters.',
  INVALID_CAPACITY: 'Capacity must be a whole number from 1 to 100,000.',
  INVALID_START: 'Enter a valid start date and time.',
  INVALID_VENUE: 'Venue must be 200 characters or fewer.',
  INVALID_DESCRIPTION: 'Description must be 2000 characters or fewer.',
  INVALID_QUANTITY: 'Choose a number of seats this event can hold.',
  SOLD_OUT: 'Sold out. Someone else took the last seats.',
  ACTIVE_HOLD_EXISTS: 'You already have seats on hold for this event. Confirm or cancel that hold first.',
  INVALID_PAGE: 'That page of results does not exist.',
  INVALID_QUERY: 'Search text must be 100 characters or fewer.',
  INVALID_DATE: 'Enter valid dates.',
  EVENT_NOT_FOUND: 'This event does not exist or was removed.',
  HOLD_NOT_FOUND: 'This hold was not found.',
  BOOKING_NOT_FOUND: 'This booking was not found.',
  HOLD_EXPIRED: 'Your hold expired before it was confirmed, so the seats were released. Hold seats again to book.',
  HOLD_CANCELLED: 'This hold was cancelled, so it cannot be confirmed.',
  HOLD_ALREADY_CONFIRMED: 'This hold is already confirmed. See My bookings.',
  IDEMPOTENCY_KEY_REUSED: 'This confirmation could not be matched to your hold. Refresh the page and try again.',
  BUSY_TRY_AGAIN: 'The event is busy right now. Nothing was changed. Please try again.',
  UNAUTHENTICATED: 'Your session ended. Please log in again.',
  FORBIDDEN: 'Your account does not have access to this.',
};

const GENERIC = 'Something went wrong. Please try again.';

export function messageFor(err) {
  if (!err) return GENERIC;
  if (err.code === 'NOT_ENOUGH_SEATS' && err.details && typeof err.details.available === 'number') {
    const n = err.details.available;
    return `Only ${n} ${n === 1 ? 'seat is' : 'seats are'} left. Choose ${n} or fewer.`;
  }
  if (err.code === 'INVALID_QUANTITY' && err.details && typeof err.details.maxPerHold === 'number') {
    const n = err.details.maxPerHold;
    return `You can hold up to ${n} ${n === 1 ? 'seat' : 'seats'} at a time.`;
  }
  return MESSAGES[err.code] || GENERIC;
}
