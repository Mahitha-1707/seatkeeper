// Maps API error codes to user-facing text. Raw backend messages are never shown directly,
// so an unexpected server response can only ever produce one of these sentences.

const MESSAGES = {
  NETWORK_ERROR: 'We could not reach SeatKeeper. Check your connection and try again.',
  TIMEOUT: 'The server took too long to respond. Please try again.',
  INVALID_CREDENTIALS: 'Email or password is incorrect.',
  EMAIL_TAKEN: 'An account with this email already exists. Sign in instead.',
  INVALID_EMAIL: 'Enter a valid email address.',
  INVALID_PASSWORD: 'Password must be 8 to 72 characters.',
  INVALID_NAME: 'Enter a name of 1 to 200 characters.',
  INVALID_CAPACITY: 'Capacity must be a whole number from 1 to 100,000.',
  INVALID_PRICE: 'Price must be a whole number of rupees from 0 (free) to 1,00,000.',
  INVALID_START: 'Enter a valid start date and time.',
  INVALID_END: 'The end time must be after the start time. Set a start time first.',
  INVALID_VENUE: 'Venue must be 200 characters or fewer.',
  INVALID_DESCRIPTION: 'Description must be 2000 characters or fewer.',
  INVALID_QUANTITY: 'Choose a number of seats this event can hold.',
  SOLD_OUT: 'Sold out. Someone else took the last seats.',
  ACTIVE_HOLD_EXISTS: 'You already have seats on hold for this event. Confirm or cancel that hold first.',
  INVALID_CODE: 'That code is not right. Check the latest email and try again.',
  CODE_EXPIRED: 'This code has expired. Request a new code.',
  CODE_REPLACED: 'A newer code was sent. Use the code from the latest email.',
  CODE_ALREADY_USED: 'This code was already used. Request a new code.',
  TOO_MANY_ATTEMPTS: 'Too many wrong codes. Request a new code.',
  RESEND_COOLDOWN: 'Please wait a moment before requesting another code.',
  RATE_LIMITED: 'Too many codes were requested. Try again later.',
  CHALLENGE_NOT_FOUND: 'This sign-up has expired. Enter your email again.',
  INVALID_CHALLENGE: 'This sign-up has expired. Enter your email again.',
  INVALID_ENROLLMENT: 'This step has expired. Verify your email again.',
  ENROLLMENT_EXPIRED: 'This step timed out. Verify your email again.',
  ENROLLMENT_USED: 'This sign-up was already completed. Sign in instead.',
  INVALID_RESET: 'This reset has expired. Request a new code.',
  RESET_EXPIRED: 'This step timed out. Request a new code.',
  RESET_USED: 'This reset was already completed. Sign in with your new password.',
  VERIFICATION_REQUIRED: 'Please sign up with an email verification code.',
  INVALID_PAGE: 'That page of results does not exist.',
  INVALID_QUERY: 'Search text must be 100 characters or fewer.',
  INVALID_DATE: 'Enter valid dates.',
  EVENT_NOT_FOUND: 'This event does not exist or was removed.',
  HOLD_NOT_FOUND: 'This hold was not found.',
  BOOKING_NOT_FOUND: 'This booking was not found.',
  BOOKING_CLOSED: 'Booking for this event is closed.',
  BOOKING_USED: 'This ticket was already used at the entrance, so the booking cannot be cancelled.',
  INVALID_CONTACT_EMAIL: 'Enter a valid contact email address, or leave it empty.',
  INVALID_CONTACT_PHONE: 'Enter a contact phone of 6 to 30 characters (digits, spaces, +, - or brackets), or leave it empty.',
  BOOKING_CANCELLED: 'This booking was cancelled, so it has no ticket.',
  TICKET_UNAVAILABLE: 'The ticket could not be created right now. Please try again.',
  INVALID_TIMEZONE: 'Your device time zone was not recognised. Please try again.',
  HOLD_EXPIRED: 'Your hold expired before it was confirmed, so the seats were released. Hold seats again to book.',
  HOLD_CANCELLED: 'This hold was cancelled, so it cannot be confirmed.',
  HOLD_ALREADY_CONFIRMED: 'This hold is already confirmed. See My bookings.',
  IDEMPOTENCY_KEY_REUSED: 'This confirmation could not be matched to your hold. Refresh the page and try again.',
  BUSY_TRY_AGAIN: 'The event is busy right now. Nothing was changed. Please try again.',
  UNAUTHENTICATED: 'Your session ended. Please sign in again.',
  FORBIDDEN: 'Your account does not have access to this.',
};

const GENERIC = 'Something went wrong. Please try again.';

export function messageFor(err) {
  if (!err) return GENERIC;
  if (err.code === 'NOT_ENOUGH_SEATS' && err.details && typeof err.details.available === 'number') {
    const n = err.details.available;
    return `Only ${n} ${n === 1 ? 'seat is' : 'seats are'} left. Choose ${n} or fewer.`;
  }
  if (err.code === 'INVALID_CODE' && err.details && typeof err.details.attemptsLeft === 'number') {
    const n = err.details.attemptsLeft;
    return `That code is not right. ${n} ${n === 1 ? 'attempt' : 'attempts'} left.`;
  }
  if ((err.code === 'RATE_LIMITED' || err.code === 'RESEND_COOLDOWN') && err.details && err.details.retryAfterSeconds) {
    const s = err.details.retryAfterSeconds;
    const wait = s >= 120 ? `${Math.ceil(s / 60)} minutes` : `${s} seconds`;
    return `${MESSAGES[err.code]} You can try again in ${wait}.`;
  }
  if (err.code === 'INVALID_QUANTITY' && err.details && typeof err.details.maxPerHold === 'number') {
    const n = err.details.maxPerHold;
    return `You can hold up to ${n} ${n === 1 ? 'seat' : 'seats'} at a time.`;
  }
  return MESSAGES[err.code] || GENERIC;
}
