# Booking design: states, locking, expiry, idempotency, fairness

This describes what the code on `gates/hardening` actually does. Every claim names the code or test that implements or proves it.

## 1. States and permitted transitions

### Event (`events.status`, V5)
| From | To | Who / how | Notes |
| --- | --- | --- | --- |
| (new) | DRAFT | organiser, `POST /api/events` | default for new events |
| (new) | PUBLISHED | organiser, `POST /api/events` with `"publish": true` | |
| DRAFT | PUBLISHED | creator only, `POST /api/events/{id}/publish` | repeat is a no-op |

`capacity` is set once at creation. No endpoint or UI updates it. Only PUBLISHED events are listed (`GET /api/events`) or holdable. A draft is returned only to its creator; to anyone else it is a 404 (`PublishIT`).

### Hold (`holds.status`)
| From | To | Trigger | Seats |
| --- | --- | --- | --- |
| (new) | HELD | `POST /api/events/{id}/holds` | taken from inventory |
| HELD | CONFIRMED | owner confirms before `expires_at` | move to the booking in the same transaction |
| HELD | CANCELLED | owner cancels before `expires_at` | returned once |
| HELD | EXPIRED | cleanup worker, at or after `expires_at` | already returned at the deadline (see 3) |
| CONFIRMED, CANCELLED, EXPIRED | none | terminal | |

### Booking (`bookings.status`)
| From | To | Trigger | Seats |
| --- | --- | --- | --- |
| (new) | CONFIRMED | created by the HELD to CONFIRMED transition | taken (moved from the hold) |
| CONFIRMED | CANCELLED | owner cancels | returned once |
| CANCELLED | none | terminal | |

At most one booking per hold: `UNIQUE (bookings.hold_id)`.

## 2. Inventory protocol (G1)

Chosen approach: **per-event row lock** (`SELECT ... FOR UPDATE` on `events`) inside a Spring-managed transaction at READ COMMITTED (`InventoryTransactions`), plus a **conditional insert** for the capacity decision.

Every inventory change (hold, confirm, cancel hold, cancel booking, expiry sweep) does, in order:
1. Lock the event row (`Inventory.lockEvent`). Lock order is always event first, then hold or booking rows, which prevents lock-order deadlocks between these operations.
2. Read database time `UTC_TIMESTAMP(6)` in a separate statement (`Inventory.dbNow`), after the lock.
3. Re-read the hold or booking it acts on (`... FOR UPDATE`). READ COMMITTED means this read sees the latest committed state, not a snapshot from before the lock wait.
4. Change state with guarded statements:
   - Hold: `INSERT INTO holds ... SELECT ... WHERE capacity - unexpired HELD seats - CONFIRMED seats >= :n`. 0 rows inserted means refused (409). MySQL makes the capacity decision, not Java.
   - Confirm: `UPDATE holds SET status='CONFIRMED' WHERE id=? AND status='HELD' AND expires_at > now`, then insert the booking and the idempotency record, all in one transaction.
   - Cancel: `UPDATE ... WHERE status='HELD'` or `WHERE status='CONFIRMED'`; the released count comes from rows affected, so repeats release 0.
   - Expiry: `UPDATE holds SET status='EXPIRED' WHERE event_id=? AND status='HELD' AND expires_at <= now`.
5. Commit. A failed request rolls back completely and leaves inventory unchanged.

Invariant: `active HELD seats + CONFIRMED seats <= capacity`, measured continuously during `LoadIT` by a sampler thread (max observed equals capacity, never above).

Transient failures: InnoDB deadlock or lock-wait timeout is retried up to 3 times with jittered backoff (`InventoryTransactions`, `InventoryTransactionsTest`). This is safe because the failed attempt was rolled back and each attempt re-reads its state after the lock. After 3 failures the client gets `503 BUSY_TRY_AGAIN` with nothing changed.

Multiple instances: the lock is in MySQL, so it serializes requests from any number of app instances (`ConcurrencyIT` two-instance test). No in-memory lock or cache is involved. Email and other network calls are never made inside these transactions.

## 3. Expiry (G2)

- `expires_at = DB time at grant + 120 s`. The API returns `expiresAt` and `serverTime`; the UI countdown is informational.
- Boundary, applied identically everywhere: a hold is **active while `now < expires_at`** and **expired when `now >= expires_at`** (availability, hold, confirm and the sweep all use `expires_at > now` for active and `expires_at <= now` for expired).
- Lazy expiry gives correctness: an expired HELD row stops counting the instant its deadline passes, even if the user closed the browser and even if the worker is late (`ExpiryCleanupIT` runs with the worker disabled).
- `HoldExpiryWorker` materialises `EXPIRED` every 15 s. It is stateless (restart-safe) and takes the same event lock with a guarded update, so concurrent sweeps from several instances, cancels and confirms never release seats twice (`ExpiryCleanupIT.concurrentSweepsCancelsAndNewHoldsNeverReleaseTwice`). It logs `hold_expiry_cleanup_overdue` when HELD rows stay past their deadline by more than 300 s.
- Confirm racing expiry at the deadline is always consistent: a booking exists if and only if the hold is CONFIRMED (`DeadlineIT`).

## 4. Idempotent confirm (G3)

- `Idempotency-Key` header is required (8 to 100 characters).
- Records live in `confirmations` with `UNIQUE (user_id, operation, idempotency_key)`, a `request_hash` = SHA-256 of `CONFIRM_HOLD:<holdId>` (the confirm request has no body; the hold id in the path is the whole request), the booking id, and the exact response status and body.
- Order inside the transaction: ownership check, then **replay check before any lifecycle or expiry check**, then event lock, replay check again, then deadline and state checks, then convert.
- Same user + same key + same request returns the stored response byte for byte with `Idempotent-Replayed: true`, also after the hold deadline, after the booking is cancelled and after an application restart (`ExpiryIT`, `IdempotencyIT`).
- Same key with a different request (different hold) is rejected with `422 IDEMPOTENCY_KEY_REUSED`.
- Different keys on the same hold: the first commits, the rest get `409 HOLD_ALREADY_CONFIRMED`; `UNIQUE hold_id` backs this at the database level (`ConcurrencyIT`).
- Concurrent same-key requests that collide on the unique key roll back and resolve from the committed record.
- Retention: records are kept as long as the booking they point to (no expiry), so a retry at any later time still replays.
- Client: the React app creates one key per hold, keeps it in `sessionStorage`, and reuses it for automatic retries on timeout or network error and for manual retries.

## 5. Ownership (G4)

Identity comes only from the bearer token, looked up in MySQL on every request. Confirm, cancel hold, cancel booking and My Bookings all require `user_id = me`; another user's ids return 404 and change nothing (`SecurityIT`). Idempotency records are scoped by user. Organiser endpoints require `ROLE_ORGANISER`, and publish and the dashboard are limited to the organiser's own events (`PublishIT`).

## 6. Fairness and ordering policy

SeatKeeper uses **transactional admission without a queue**:
- Requests for one event are admitted one at a time, in the order they acquire the event-row lock. InnoDB does not guarantee that lock waiters are granted in arrival order, so this is **not strict FIFO**. The guarantee is that each admission decision sees all previously committed decisions.
- Each request is decided on its own and **all or nothing**: the full quantity is granted or the request is refused with the number of seats left. Quantities are never reduced (`FairnessIT.holdsAreAllOrNothingAndNeverReduced`).
- A request that does not fit is refused immediately and does not block later, smaller requests (`FairnessIT.aLargeRequestThatDoesNotFitDoesNotBlockSmallerOnes`).
- Limits, checked under the event lock: at most **10 seats per hold** (`app.limits.max-seats-per-hold`, also capped by capacity) and **one active hold per user per event** (`app.limits.max-active-holds-per-user-per-event`). Duplicate clicks therefore produce one hold (`FairnessIT.duplicateHoldRequestsFromOneUserGrantOnlyOneHold`).
- Abandoned requests release automatically at the deadline (section 3). Worker restarts lose nothing because the worker holds no state.
- Tested under contention with mixed quantities (`LoadIT`, `ConcurrencyIT`).

A durable per-event FIFO queue was not implemented: the challenge does not require strict ordering, and lock-based admission already guarantees no oversell. If strict FIFO becomes a requirement, the design would be a `hold_requests` table ordered by a server-assigned sequence, drained by a worker under the event lock, with the 2-minute timer starting only when seats are granted.
