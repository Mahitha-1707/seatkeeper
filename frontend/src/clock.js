// Countdowns use the server's clock, not the device clock. Every API response that
// carries serverTime updates the offset between the two.

let offsetMs = 0;

export function syncClock(serverTime) {
  const server = Date.parse(serverTime);
  if (!Number.isNaN(server)) offsetMs = server - Date.now();
}

export function serverNow() {
  return Date.now() + offsetMs;
}

export function msUntil(isoTime) {
  return Date.parse(isoTime) - serverNow();
}

export function formatRemaining(ms) {
  const total = Math.max(0, Math.ceil(ms / 1000));
  const minutes = Math.floor(total / 60);
  const seconds = String(total % 60).padStart(2, '0');
  return `${minutes}:${seconds}`;
}

export function formatTime(isoTime) {
  return new Date(isoTime).toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' });
}

export function formatDateTime(isoTime) {
  return new Date(isoTime).toLocaleString([], {
    day: 'numeric', month: 'short', hour: '2-digit', minute: '2-digit',
  });
}

export function seats(n) {
  return `${n} ${n === 1 ? 'seat' : 'seats'}`;
}
