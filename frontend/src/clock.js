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
