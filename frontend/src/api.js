// API client. All requests go to /api on the same origin
// (Vite proxy in development, Spring Boot itself in production).

const TOKEN_KEY = 'seatkeeper.token';
const CONFIRM_KEYS = 'seatkeeper.confirmKeys';

export class ApiError extends Error {
  constructor(status, code, message, details = {}) {
    super(message);
    this.status = status;
    this.code = code;
    this.details = details;
  }

  /** True when we do not know whether the server applied the request. */
  get retryable() {
    return this.status === 0 || this.status === 502 || this.status === 503 || this.status === 504;
  }
}

function readStorage(key) {
  try {
    return window.localStorage.getItem(key);
  } catch {
    return null;
  }
}

function writeStorage(key, value) {
  try {
    if (value === null) window.localStorage.removeItem(key);
    else window.localStorage.setItem(key, value);
  } catch {
    // Storage blocked: the app still works for this page load.
  }
}

export function getToken() {
  return readStorage(TOKEN_KEY);
}

export function setToken(token) {
  writeStorage(TOKEN_KEY, token);
}

// ---------------------------------------------------------------- waking a sleeping server
// Free hosting can put the server to sleep when nobody uses it, and starting it takes about a minute.
// Requests wait for it here, so people see a "connecting" message and not an error.

const ASLEEP_AFTER_MS = 8 * 60 * 1000;
const WAKE_LIMIT_MS = 150 * 1000;
let lastAnswerAt = 0;
let waking = null;

async function waitForServer() {
  const started = Date.now();
  const announce = (on) => window.dispatchEvent(new CustomEvent('seatkeeper:waking', { detail: on }));
  const slow = setTimeout(() => announce(true), 2500);
  try {
    for (let failures = 0; Date.now() - started < WAKE_LIMIT_MS;) {
      const controller = new AbortController();
      const timer = setTimeout(() => controller.abort(), 60000);
      try {
        const res = await fetch('/api/health', { cache: 'no-store', signal: controller.signal });
        if (res.ok) {
          lastAnswerAt = Date.now();
          return true;
        }
      } catch (err) {
        failures += 1;
        if (err.name !== 'AbortError' && failures >= 3) return false; // offline, not asleep
      } finally {
        clearTimeout(timer);
      }
      await sleep(2000);
    }
    return false;
  } finally {
    clearTimeout(slow);
    announce(false);
  }
}

/** Resolves when the server answers (true) or cannot be reached (false). Callers share one wait. */
export function wakeServer() {
  if (!waking) waking = waitForServer().finally(() => { waking = null; });
  return waking;
}

/** A timeout or gateway error that the app itself did not send: the server may be starting up. */
function looksAsleep(err) {
  return err.code === 'TIMEOUT' || /^HTTP_50[0234]$/.test(err.code);
}

async function request(method, path, options) {
  // Changes are sent once, to a server known to be up: a sign-up that timed out could have worked.
  if (method !== 'GET' && Date.now() - lastAnswerAt > ASLEEP_AFTER_MS) await wakeServer();
  try {
    return await send(method, path, options);
  } catch (err) {
    if (method === 'GET' && looksAsleep(err) && await wakeServer()) return send(method, path, options);
    throw err;
  }
}

async function send(method, path, { body, headers = {}, timeoutMs = 15000 } = {}) {
  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), timeoutMs);
  const token = getToken();
  const init = {
    method,
    headers: { Accept: 'application/json', ...headers },
    signal: controller.signal,
  };
  if (token) init.headers.Authorization = `Bearer ${token}`;
  if (body !== undefined) {
    init.headers['Content-Type'] = 'application/json';
    init.body = JSON.stringify(body);
  }

  let res;
  try {
    res = await fetch(`/api${path}`, init);
  } catch (err) {
    const timedOut = err && err.name === 'AbortError';
    throw new ApiError(
      0,
      timedOut ? 'TIMEOUT' : 'NETWORK_ERROR',
      timedOut ? 'The server took too long to respond.' : 'Could not reach the server. Check your connection.',
    );
  } finally {
    clearTimeout(timer);
  }

  let data = null;
  const text = await res.text();
  if (text) {
    try {
      data = JSON.parse(text);
    } catch {
      data = null;
    }
  }

  if (res.ok || (data && data.error)) lastAnswerAt = Date.now();
  if (!res.ok) {
    if (res.status === 401 && token) {
      setToken(null);
      window.dispatchEvent(new Event('seatkeeper:signed-out'));
    }
    const code = (data && data.error) || `HTTP_${res.status}`;
    const message = (data && data.message) || `Request failed (${res.status}).`;
    throw new ApiError(res.status, code, message, data || {});
  }
  return { data, headers: res.headers };
}

const sleep = (ms) => new Promise((resolve) => setTimeout(resolve, ms));

// ---------------------------------------------------------------- auth

// A server that has just started is slow for its first few requests.
const AUTH_TIMEOUT_MS = 45000;

export async function signup(email, password, displayName, role) {
  const { data } = await request('POST', '/auth/signup', { body: { email, password, displayName, role }, timeoutMs: AUTH_TIMEOUT_MS });
  setToken(data.token);
  return data.user;
}

// ---- verified signup (email code); used when /api/auth/config says emailVerification is on

export async function authConfig() {
  return (await request('GET', '/auth/config')).data;
}

export async function signupStart(name, email) {
  return (await request('POST', '/auth/signup/start', { body: { name, email } })).data;
}

export async function signupResend(challengeId) {
  return (await request('POST', '/auth/signup/resend', { body: { challengeId } })).data;
}

export async function signupVerify(challengeId, code) {
  return (await request('POST', '/auth/signup/verify', { body: { challengeId, code } })).data;
}

export async function signupComplete(enrollmentToken, password, role) {
  const { data } = await request('POST', '/auth/signup/complete', { body: { enrollmentToken, password, role } });
  setToken(data.token);
  return data.user;
}

// ---- password reset (email code); used when /api/auth/config says passwordReset is on

export async function resetStart(email) {
  return (await request('POST', '/auth/password-reset/start', { body: { email } })).data;
}

export async function resetResend(challengeId) {
  return (await request('POST', '/auth/password-reset/resend', { body: { challengeId } })).data;
}

export async function resetVerify(challengeId, code) {
  return (await request('POST', '/auth/password-reset/verify', { body: { challengeId, code } })).data;
}

export async function resetComplete(resetToken, password) {
  const { data } = await request('POST', '/auth/password-reset/complete', { body: { resetToken, password } });
  setToken(data.token);
  return data.user;
}

export async function login(email, password) {
  const { data } = await request('POST', '/auth/login', { body: { email, password }, timeoutMs: AUTH_TIMEOUT_MS });
  setToken(data.token);
  return data.user;
}

export async function logout() {
  try {
    await request('POST', '/auth/logout');
  } finally {
    setToken(null);
  }
}

export async function me() {
  return (await request('GET', '/auth/me')).data;
}

// ---------------------------------------------------------------- events

/** params: { q, from, to (ISO instants), page, size }. Empty values are left out. */
export async function listEvents(params = {}) {
  const qs = new URLSearchParams();
  Object.entries(params).forEach(([k, v]) => {
    if (v !== undefined && v !== null && v !== '') qs.set(k, String(v));
  });
  const suffix = qs.toString() ? `?${qs}` : '';
  return (await request('GET', `/events${suffix}`)).data;
}

export async function getEvent(id) {
  return (await request('GET', `/events/${id}`)).data;
}

/** payload: { name, capacity, startsAt (ISO UTC or null), venue, online, description, publish } */
export async function createEvent(payload) {
  return (await request('POST', '/events', { body: payload })).data;
}

export async function publishEvent(id) {
  return (await request('POST', `/events/${id}/publish`)).data;
}

/** Organisers: replace an event's editable details (not capacity). Resolves to { event, notified }. */
export async function updateEvent(id, details) {
  return (await request('PUT', `/events/${id}`, { body: details })).data;
}

export async function closeBooking(id) {
  return (await request('POST', `/events/${id}/booking/close`)).data;
}

export async function openBooking(id) {
  return (await request('POST', `/events/${id}/booking/open`)).data;
}

// ---------------------------------------------------------------- notifications (attendees)

export async function notifications() {
  return (await request('GET', '/me/notifications')).data;
}

export async function readAllNotifications() {
  return (await request('POST', '/me/notifications/read')).data;
}

function codeTail(code) {
  return code.trim().split(':').pop().replace(/[^0-9a-z]/gi, '');
}

/** Organisers: look up a ticket's entry code (as printed, or the QR text) for one of their events. */
export async function checkTicket(code) {
  return (await request('GET', `/organiser/tickets/${encodeURIComponent(codeTail(code))}`)).data;
}

/** Organisers: admit a ticket at the door. result is ADMITTED, ALREADY_USED or CANCELLED. */
export async function checkInTicket(code) {
  return (await request('POST', `/organiser/tickets/${encodeURIComponent(codeTail(code))}/check-in`)).data;
}

export async function organiserEvents() {
  return (await request('GET', '/organiser/events')).data;
}

export async function attendees(eventId, q) {
  const suffix = q ? `?q=${encodeURIComponent(q)}` : '';
  return (await request('GET', `/organiser/events/${eventId}/attendees${suffix}`)).data;
}

/**
 * Downloads the attendee CSV. The API needs the bearer token, so a plain link cannot be used:
 * fetch the file, then hand it to the browser as a download.
 */
export async function downloadAttendeesCsv(eventId, q) {
  const suffix = q ? `?q=${encodeURIComponent(q)}` : '';
  const res = await fetch(`/api/organiser/events/${eventId}/attendees.csv${suffix}`, {
    headers: { Authorization: `Bearer ${getToken()}` },
  });
  if (!res.ok) throw new ApiError(res.status, res.status === 404 ? 'EVENT_NOT_FOUND' : `HTTP_${res.status}`, 'Download failed.');
  const blob = await res.blob();
  const url = URL.createObjectURL(blob);
  const a = document.createElement('a');
  a.href = url;
  a.download = `event-${eventId}-attendees.csv`;
  document.body.appendChild(a);
  a.click();
  a.remove();
  URL.revokeObjectURL(url);
}

export async function holdSeats(eventId, quantity) {
  return (await request('POST', `/events/${eventId}/holds`, { body: { quantity } })).data;
}

// ---------------------------------------------------------------- confirm (idempotent)

function loadConfirmKeys() {
  try {
    return JSON.parse(window.sessionStorage.getItem(CONFIRM_KEYS) || '{}');
  } catch {
    return {};
  }
}

function saveConfirmKeys(keys) {
  try {
    window.sessionStorage.setItem(CONFIRM_KEYS, JSON.stringify(keys));
  } catch {
    // ignore
  }
}

function newKey() {
  if (window.crypto && typeof window.crypto.randomUUID === 'function') {
    return window.crypto.randomUUID();
  }
  const bytes = new Uint8Array(16);
  window.crypto.getRandomValues(bytes);
  return Array.from(bytes, (b) => b.toString(16).padStart(2, '0')).join('');
}

/**
 * One Idempotency-Key per hold. It is created on the first attempt, kept in sessionStorage
 * and reused for every retry of that hold's confirmation (timeouts, network errors, a page
 * reload, or the user pressing Confirm again). The server returns the original booking.
 */
export function confirmKeyFor(holdId) {
  const keys = loadConfirmKeys();
  if (!keys[holdId]) {
    keys[holdId] = newKey();
    saveConfirmKeys(keys);
  }
  return keys[holdId];
}

export async function confirmHold(holdId, { attempts = 3 } = {}) {
  const key = confirmKeyFor(holdId);
  let lastError;
  for (let attempt = 1; attempt <= attempts; attempt += 1) {
    try {
      const { data } = await request('POST', `/holds/${holdId}/confirm`, {
        headers: { 'Idempotency-Key': key },
        timeoutMs: 10000,
      });
      return data;
    } catch (err) {
      lastError = err;
      if (!(err instanceof ApiError) || !err.retryable || attempt === attempts) break;
      await sleep(500 * attempt);
    }
  }
  throw lastError;
}

// ---------------------------------------------------------------- cancel / mine

export async function cancelHold(holdId) {
  return (await request('POST', `/holds/${holdId}/cancel`)).data;
}

export async function cancelBooking(bookingId) {
  return (await request('POST', `/bookings/${bookingId}/cancel`)).data;
}

/**
 * Downloads a confirmed booking's ticket as a PDF and saves it through the browser.
 * The server builds it from the stored booking; the browser's time zone sets the printed times.
 * Resolves to { filename } once the file has been handed to the browser.
 */
export async function downloadTicket(bookingId, { timeoutMs = 30000 } = {}) {
  let tz = '';
  try {
    tz = Intl.DateTimeFormat().resolvedOptions().timeZone || '';
  } catch {
    tz = '';
  }
  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), timeoutMs);
  const token = getToken();
  const headers = { Accept: 'application/pdf, application/json' };
  if (token) headers.Authorization = `Bearer ${token}`;
  let res;
  try {
    res = await fetch(`/api/bookings/${bookingId}/ticket${tz ? `?tz=${encodeURIComponent(tz)}` : ''}`,
      { headers, signal: controller.signal });
  } catch (err) {
    const timedOut = err && err.name === 'AbortError';
    throw new ApiError(0, timedOut ? 'TIMEOUT' : 'NETWORK_ERROR',
      timedOut ? 'The server took too long to respond.' : 'Could not reach the server.');
  } finally {
    clearTimeout(timer);
  }
  if (!res.ok) {
    let data = null;
    try {
      data = await res.json();
    } catch {
      data = null;
    }
    if (res.status === 401 && token) {
      setToken(null);
      window.dispatchEvent(new Event('seatkeeper:signed-out'));
    }
    throw new ApiError(res.status, (data && data.error) || `HTTP_${res.status}`,
      (data && data.message) || `Request failed (${res.status}).`, data || {});
  }
  const blob = await res.blob();
  if (!blob.size || !(res.headers.get('Content-Type') || '').includes('application/pdf')) {
    throw new ApiError(res.status, 'TICKET_UNAVAILABLE', 'The ticket file was empty.');
  }
  const disposition = res.headers.get('Content-Disposition') || '';
  const match = disposition.match(/filename="?([^";]+)"?/i);
  const filename = match ? match[1] : `SeatKeeper-ticket-${bookingId}.pdf`;
  const url = URL.createObjectURL(blob);
  const link = document.createElement('a');
  link.href = url;
  link.download = filename;
  link.rel = 'noopener';
  document.body.appendChild(link);
  link.click();
  link.remove();
  // Revoke later: some browsers read the blob after click() returns.
  setTimeout(() => URL.revokeObjectURL(url), 60000);
  return { filename };
}

export async function myBookings() {
  return (await request('GET', '/me/bookings')).data;
}
