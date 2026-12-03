# Seatkeeper: event seat booking

Organisers create events (a workshop, for example) with a fixed seat capacity. Signed-in users hold seats for two minutes, then confirm or cancel. The backend guarantees that it never allocates more seats than exist, even when many users book at the same moment on several backend instances.

Also included: event prices paid at the venue, PDF tickets with a QR code, checking tickets in at the door with the camera, upcoming/ongoing/completed events, booking that closes by itself when an event starts, and notifications when an event you booked changes.

| Part | Stack | Folder |
| --- | --- | --- |
| Database | MySQL 8+ (InnoDB), Flyway migrations | `database/`, `backend/src/main/resources/db/migration/` |
| Backend | Java 21, Spring Boot 3.5, Spring Web, Spring Security, Spring JDBC, Spring Mail, PDFBox and ZXing (PDF tickets with QR codes), Maven, JUnit 5 | `backend/` |
| Frontend | React 18 + Vite 5, React Router 7, jsQR (camera ticket scanning), JavaScript/JSX, plain CSS, npm | `frontend/` |

```
snovasys/
├── README.md, PROMPTS.md, Dockerfile, .env.example
├── database/   01_create_database_and_user.sql, 02_verify.sql, 03_make_organiser.sql
├── backend/    Spring Boot API: pom.xml, mvnw; src/main/java/com/seatkeeper/{auth,booking,ticket,email,common}
│               Flyway migrations V1 to V12 in src/main/resources/db/migration; integration tests in src/test
└── frontend/   React app: src/{pages,components}, styles.css
```

## Quick start (any computer)

You need **JDK 21**, **Node.js 22** (with npm) and **MySQL 8.0 or newer** running locally. No IDE is required, and no email setup: email codes are off by default, so signup is one step.

**1. Create the databases and the app user** (once, as a MySQL admin). Open `database/01_create_database_and_user.sql`, replace `CHANGE_ME_APP_PASSWORD` with a password of your own, then run:

```bash
mysql -u root -p < database/01_create_database_and_user.sql
```

**2. Start the backend** on http://localhost:8080. Flyway creates every table on first start.

macOS or Linux:
```bash
cd backend
DB_PASSWORD='your-password' ./mvnw spring-boot:run
```

Windows PowerShell:
```powershell
cd backend
$env:DB_PASSWORD = 'your-password'
.\mvnw.cmd spring-boot:run
```

**3. Start the frontend** in a second terminal, then open http://localhost:5173. Vite forwards `/api` to the backend.

```bash
cd frontend
npm ci
npm run dev
```

**4. Try it.** Sign up and choose **Organiser**, create an event and tick **Publish now**. In a private window, sign up with another email and choose **Attendee**, hold seats, then confirm.

**5. Run the tests** (87 tests, nearly all on real MySQL, using the `seatbook_test` database from step 1):

```bash
cd backend
DB_PASSWORD='your-password' ./mvnw test        # Windows: $env:DB_PASSWORD = '...'; .\mvnw.cmd test
```

**Docker instead of steps 2 and 3:** the root `Dockerfile` builds the frontend into the backend and serves both on port 8080 (it is what the staging service on Render builds). Point it at any MySQL 8 database:

```bash
docker build -t seatkeeper .
docker run -p 8080:8080 -e DB_URL='jdbc:mysql://HOST:3306/seatbook?connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true' -e DB_USERNAME=seatbook_app -e DB_PASSWORD='your-password' seatkeeper
```

Optional settings (email codes, organiser seeding, separate migration user) are listed under [Environment variables](#environment-variables). The sections below describe the same setup step by step with MySQL Workbench, Spring Tools and VS Code.

## Local ports and startup order

1. **MySQL Server** on `localhost:3306`
2. **Spring Boot** on `http://localhost:8080` (API under `/api`)
3. **React (Vite dev server)** on `http://localhost:5173`. Open this URL in the browser. Vite proxies `/api` to port 8080.

---

## 1. MySQL database (MySQL Workbench)

### Connect Workbench to your local server
1. Open MySQL Workbench. Under **MySQL Connections**, click **+**.
2. Connection Name: `Local MySQL`. Hostname: `127.0.0.1`. Port: `3306`. Username: `root`.
3. Click **Store in Vault...** and enter your root password, then **Test Connection**, then **OK**.
4. Double-click the connection to open a SQL editor.

### Create the databases and the application user
1. **File > Open SQL Script...** and choose `database/01_create_database_and_user.sql`.
2. Replace `CHANGE_ME_APP_PASSWORD` with a password of your own. Do not save that edit into Git.
3. Click the lightning bolt (Execute). The last result shows the grants for `seatbook_app`.

This creates `seatbook` (the app), `seatbook_test` (integration tests only) and the user `seatbook_app@localhost`. Flyway creates the tables when Spring Boot starts. Do not create the tables by hand.

### Migrations
Flyway migration files live in `backend/src/main/resources/db/migration/` and are named `V<version>__<description>.sql`. To change the schema, add a new file numbered after the last one, such as `V13__add_event_rating.sql`; never edit a migration that has already run. Flyway records applied versions in `flyway_schema_history`.

### Verify (after Spring Boot has started once)
Open `database/02_verify.sql` and run it. It shows the Flyway history, tables, constraints, users and roles, live seat counts per event, holds with their effective status, bookings and stored confirmations. The two invariant queries at the end (section 9) must return **no rows**.

---

## 2. Spring Boot backend (Spring Tools for Eclipse)

### Import
1. **File > Import... > Maven > Existing Maven Projects > Next**.
2. Root Directory: the `backend` folder. Tick `/pom.xml` and click **Finish**. Wait for the dependency download in the bottom-right progress bar.

### Environment variables
Right-click the project, **Run As > Run Configurations...**, select (or create) **Spring Boot App > seatkeeper-backend**, open the **Environment** tab and add:

| Variable | Required | Example / default |
| --- | --- | --- |
| `DB_PASSWORD` | yes | the password you set in step 1 |
| `DB_USERNAME` | no | `seatbook_app` |
| `DB_URL` | no | `jdbc:mysql://localhost:3306/seatbook?connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true&allowPublicKeyRetrieval=true` |
| `ORGANISER_EMAIL`, `ORGANISER_PASSWORD` | no | creates or promotes a demo organiser at startup |
| `PORT` | no | `8080` |
| `DB_POOL_SIZE` | no | `20` |
| `KEEP_AWAKE` | no | `true` (only has an effect on the production Render service) |
| `APP_TIMEZONE` | no | `Asia/Kolkata` (when an event with no end time counts as over) |
| `TEST_DB_URL`, `TEST_DB_USERNAME`, `TEST_DB_PASSWORD` | no | tests default to `seatbook_test` and the `DB_*` credentials |

### Run
Right-click the project, **Run As > Spring Boot App**. The console should show `Successfully applied 12 migrations` (first run only) and `Tomcat started on port 8080`.

Quick check (new PowerShell window):
```powershell
Invoke-RestMethod http://localhost:8080/api/health
```
Expected: `status : ok`.

From a terminal instead of STS:
```powershell
cd backend
$env:DB_PASSWORD = "your-app-password"
.\mvnw.cmd spring-boot:run
```

### Account types: attendee and organiser
Everyone chooses an account type when signing up, and it cannot be changed later:
- **Attendee** (sent as `"role": "ATTENDEE"`, the default; stored as `USER`): browse events, hold, confirm and cancel seats, My bookings.
- **Organiser** (`"role": "ORGANISER"`): create and publish events, see seat numbers and the attendee list for their own events, browse events read-only. Organisers cannot hold or book seats.

The server enforces the split: an organiser calling a hold, confirm, cancel or My bookings endpoint gets 403, and an attendee calling an organiser endpoint gets 403. Any other `role` value is refused with 400 `INVALID_ROLE`. To use both sides, sign up twice with two email addresses.

Organisers can also be provisioned without the app:
- **Workbench:** run `database/03_make_organiser.sql` with an existing account's email. The role is read from MySQL on every request, so it applies immediately.
- **Startup variables:** set `ORGANISER_EMAIL` and `ORGANISER_PASSWORD` before starting Spring Boot. The account is created as organiser, or promoted if it exists (its password is not changed).

### REST endpoints
Every endpoint not marked "anyone" needs `Authorization: Bearer <token>`. Errors are JSON: `{"error": "CODE", "message": "..."}`.

| Method | Path | Who | Result |
| --- | --- | --- | --- |
| POST | `/api/auth/signup` | anyone | 201 `{token, user}`. Body `{email, password, displayName, role}`; `role` is `ATTENDEE` (default) or `ORGANISER`. 403 `VERIFICATION_REQUIRED` when email verification is on |
| GET | `/api/auth/config` | anyone | `{emailVerification, passwordReset}`: which signup and reset flows the UI shows |
| POST | `/api/auth/signup/start` | anyone | 202 `{challengeId, maskedEmail, expiresAt, resendAvailableAt, serverTime}`. Body `{name, email}`. Emails a 6-digit code |
| POST | `/api/auth/signup/resend` | anyone | 202, same shape. Body `{challengeId}`. New code; the old one stops working. 429 `RESEND_COOLDOWN` / `RATE_LIMITED` |
| POST | `/api/auth/signup/verify` | anyone | 200 `{enrollmentToken, maskedEmail, displayName, expiresAt}`. Body `{challengeId, code}`. 400 `INVALID_CODE` with `attemptsLeft`; 410 `CODE_EXPIRED`; 429 `TOO_MANY_ATTEMPTS` |
| POST | `/api/auth/signup/complete` | anyone | 201 `{token, user}`. Body `{enrollmentToken, password, role}`; `role` as for signup. The token works once |
| POST | `/api/auth/password-reset/start` | anyone | 202, same shape as signup start. Body `{email}`. A code is emailed only if the account exists; the response is identical either way |
| POST | `/api/auth/password-reset/resend` | anyone | 202. Body `{challengeId}`. Same cooldown and limits as signup (the hourly budget is shared) |
| POST | `/api/auth/password-reset/verify` | anyone | 200 `{resetToken, maskedEmail, expiresAt}`. Body `{challengeId, code}`. Same errors as signup verify |
| POST | `/api/auth/password-reset/complete` | anyone | 200 `{token, user}`. Body `{resetToken, password}`. Sets the password, signs out every session, marks the email verified, emails a "password changed" notice |
| POST | `/api/auth/login` | anyone | 200 `{token, user}` |
| POST | `/api/auth/logout` | signed in | 204, token revoked |
| GET | `/api/auth/me` | signed in | current user and role |
| GET | `/api/events?q=&from=&to=&phase=&page=&size=` | signed in | Published events only. `q` matches name or venue; `from`/`to` are ISO instants on the start time; `phase` is `UPCOMING`, `ONGOING` or `COMPLETED` (omitted: all); `page` from 0, `size` up to 50. Returns `{events, page, size, total, phaseCounts, serverTime}`. Every event carries its `phase`, worked out on each request from its real start and end times by database time: upcoming before the start (or with no date yet), ongoing until the end, completed after it. An event with no end time is ongoing until the end of its start day in `APP_TIMEZONE` (default Asia/Kolkata). Only upcoming events can be booked |
| GET | `/api/events/{id}` | signed in | one event with live `available` |
| POST | `/api/events` | organiser | 201. Body `{name, capacity, price?, startsAt?, endsAt?, venue?, online?, description?, category?, contactEmail?, contactPhone?, publish?}`; capacity is a whole number 1 to 100000 and is fixed; `price` is whole rupees per seat, collected at the venue (0, the default, is free); new events are DRAFT unless `publish` is true |
| POST | `/api/events/{id}/publish` | the event's organiser | DRAFT to PUBLISHED; repeat calls are harmless |
| GET | `/api/organiser/events` | organiser | your own events (drafts included) with `held`, `booked`, `available` |
| GET | `/api/organiser/events/{id}/attendees?q=` | the event's organiser | confirmed bookings with name, email, seats, reference and check-in time |
| GET | `/api/organiser/events/{id}/attendees.csv?q=` | the event's organiser | the same list as CSV (formula-safe) |
| PUT | `/api/events/{id}` | the event's organiser | edits name, price, start and end, venue, online, description, kind and contact (`contactEmail`, `contactPhone`); capacity cannot change. Returns `{event, notified}`: attendees with a confirmed booking get a notification listing what changed |
| POST | `/api/events/{id}/booking/close`, `/booking/open` | the event's organiser | closes booking by hand (holds and confirms return 409 `BOOKING_CLOSED` with `reason: ORGANISER`) or reopens it; booking still closes at the start time |
| POST | `/api/organiser/tickets/{code}/check-in` | the event's organiser | used by Check tickets, which scans the ticket QR with the device camera (decoded in the browser) or takes the typed code: admits a ticket once. `amountDue` is what to collect in rupees. `result` is `ADMITTED` (marked used now), `ALREADY_USED` (with `checkedInAt`) or `CANCELLED`. A used booking cannot be cancelled (409 `BOOKING_USED`) |
| GET | `/api/organiser/tickets/{code}` | the event's organiser | looks a ticket's entry code up without admitting it: booking reference, attendee name, seats, status (`CONFIRMED` or `CANCELLED`); 404 for codes from other organisers' events |
| POST | `/api/events/{id}/holds` | attendee | 201 `{id, quantity, status, createdAt, expiresAt, serverTime}`; 409 `SOLD_OUT` / `NOT_ENOUGH_SEATS`; 409 `ACTIVE_HOLD_EXISTS` while you already hold seats for this event; 400 `INVALID_QUANTITY` above 10 seats; 409 `BOOKING_CLOSED` once the event's start time has passed (events with no date stay open). A hold made less than 2 minutes before the start expires at the start |
| POST | `/api/holds/{id}/confirm` | attendee, hold owner | header `Idempotency-Key` required. 201 booking; replay returns the same body with `Idempotent-Replayed: true`; 409 `HOLD_EXPIRED` / `HOLD_CANCELLED` / `HOLD_ALREADY_CONFIRMED` / `BOOKING_CLOSED` (after the start; a replay of a confirmation made in time still returns the booking); 422 `IDEMPOTENCY_KEY_REUSED` |
| POST | `/api/holds/{id}/cancel` | attendee, hold owner | 200 `{status, seatsReleased, available}`; repeat calls release 0 |
| POST | `/api/bookings/{id}/cancel` | attendee, booking owner | 200 `{status, seatsReleased, available}`; repeat calls release 0 |
| GET | `/api/me/bookings` | attendee | your own `{holds, bookings, events, serverTime}` only |
| GET | `/api/me/notifications` | attendee | your own updates about events you booked, newest first, with `unread`; `POST /api/me/notifications/read` marks them all read |
| GET | `/api/bookings/{id}/ticket?tz=` | attendee, booking owner | the booking's admission ticket as a one-page PDF (event, attendee, date, start and end time in `tz`, venue, seats, booking date, status, entry code and QR code), in Western European text, Indian scripts, Arabic and Urdu, Greek, Cyrillic and emoji; other characters print as "?"; 404 for another user's booking, 409 `BOOKING_CANCELLED` once cancelled |
| GET | `/api/health` | anyone | `{status: "ok"}` |

Another user's hold or booking ID returns 404, the same as an ID that does not exist.

### Email verification (off by default, and off in production during judging)
With `EMAIL_VERIFICATION_ENABLED=false` (the default) signup is one step and the `/api/auth/signup/*` endpoints return 404. Password reset by emailed code has its own switch, `PASSWORD_RESET_ENABLED`, which follows `EMAIL_VERIFICATION_ENABLED` unless set; with reset off the `/api/auth/password-reset/*` endpoints return 404 and the page points to support. Production runs with signup codes off and reset on during judging, so test scripts can create accounts in one step. With it on, signup is: name and email, a 6-digit code sent by email, then a password. `POST /api/auth/signup` is then refused with 403.
- Codes come from `SecureRandom`, are stored only as an HMAC-SHA256 digest keyed by `OTP_HMAC_KEY` (at least 32 characters; startup fails without it), expire after 10 minutes, allow 5 wrong tries, and are single use. A resend replaces the previous code.
- Limits: one resend per 60 s, 5 codes per email per hour, 20 per IP per hour. Starting signup for an email that already has an account sends a "you already have an account" email instead and returns the same response, so the endpoint does not reveal which emails are registered.
- Email goes through a transactional outbox (`email_outbox`): the row is written in the same transaction as the code, a worker sends it with retries (30 s, 2 min, 10 min, 30 min) and skips codes that were replaced or used meanwhile.
- `MAIL_MODE`: `disabled` (nothing is sent), `file` (local development: writes each email to `MAIL_FILE_DIR`), `smtp` (`SMTP_HOST`, `SMTP_PORT`, `SMTP_USERNAME`, `SMTP_PASSWORD`, STARTTLS required; sender `MAIL_FROM`).
- Provider: Resend, sending domain `otp-notify.orbitqo.in` (DKIM at `resend._domainkey.otp-notify`, MX and SPF at `send.otp-notify`; the root domain's Zoho MX, SPF and DMARC are unchanged). Settings: `MAIL_FROM=SeatKeeper <no-reply@otp-notify.orbitqo.in>`, `SMTP_HOST=smtp.resend.com`, `SMTP_PORT=2587`, `SMTP_USERNAME=resend`, `SMTP_PASSWORD` = a Resend API key with sending access to that domain only.
- Accounts created before verification existed keep working and log in as before; their `email_verified_at` is empty.
- There is no bypass code, test mailbox or skip switch. Turn it on in production only after real delivery from the production domain has been checked (SPF, DKIM and DMARC set for the sending domain).

### Example requests (PowerShell, backend on port 8080)
```powershell
$base = "http://localhost:8080/api"
function Post($path, $body, $headers = @{}) {
  Invoke-RestMethod -Method Post "$base$path" -Headers $headers -ContentType "application/json" -Body ($body | ConvertTo-Json)
}

# Sign up an organiser and an attendee (email verification off, the local default)
$org  = Post "/auth/signup" @{ email = "organiser@example.com"; password = "organiser-pass-1"; displayName = "Organiser"; role = "ORGANISER" }
$user = Post "/auth/signup" @{ email = "user1@example.com"; password = "user-pass-123"; displayName = "User One"; role = "ATTENDEE" }
$orgH  = @{ Authorization = "Bearer $($org.token)" }
$userH = @{ Authorization = "Bearer $($user.token)" }

# Log in (returns a fresh token)
Post "/auth/login" @{ email = "user1@example.com"; password = "user-pass-123" }

# Create an event (organiser only; a regular user gets 403)
$event = Post "/events" @{ name = "Intro to Spring Boot workshop"; capacity = 30 } $orgH

# Availability
Invoke-RestMethod "$base/events/$($event.id)" -Headers $userH

# Hold 2 seats
$hold = Post "/events/$($event.id)/holds" @{ quantity = 2 } $userH
$hold.expiresAt

# Confirm with an Idempotency-Key, then retry with the same key: same booking, replayed
$key = [guid]::NewGuid().ToString()
$booking = Invoke-RestMethod -Method Post "$base/holds/$($hold.id)/confirm" -Headers ($userH + @{ "Idempotency-Key" = $key })
$again   = Invoke-RestMethod -Method Post "$base/holds/$($hold.id)/confirm" -Headers ($userH + @{ "Idempotency-Key" = $key })
$booking.bookingId -eq $again.bookingId   # True

# My bookings
Invoke-RestMethod "$base/me/bookings" -Headers $userH | ConvertTo-Json -Depth 5

# Cancel the booking twice: seatsReleased is 2, then 0
Invoke-RestMethod -Method Post "$base/bookings/$($booking.bookingId)/cancel" -Headers $userH
Invoke-RestMethod -Method Post "$base/bookings/$($booking.bookingId)/cancel" -Headers $userH

# Hold and cancel a hold
$h2 = Post "/events/$($event.id)/holds" @{ quantity = 1 } $userH
Invoke-RestMethod -Method Post "$base/holds/$($h2.id)/cancel" -Headers $userH

# Unauthenticated: 401
try { Invoke-RestMethod "$base/events" } catch { $_.Exception.Response.StatusCode.value__ }
```
With `curl.exe` the header is sent as `-H "Idempotency-Key: 3f1c..."`.

### MySQL integration tests
The tests start the real application on a random port, against the real `seatbook_test` MySQL database, and call it over HTTP from many threads. One test also starts a **second application instance** on the same database. A guard fails any test whose database name does not contain `test`.

```powershell
cd backend
$env:DB_PASSWORD = "your-app-password"
.\mvnw.cmd test
```
In STS: right-click the project, **Run As > Maven test** (add `DB_PASSWORD` to that run configuration's Environment tab), or right-click a single `*IT.java` class, **Run As > JUnit Test**.

| Test | What it proves |
| --- | --- |
| `ConcurrencyIT.twoUsersRaceForTheLastSeat_exactlyOneHoldSucceeds` | 15 rounds of two users racing for 1 seat: exactly one 201, one 409 `SOLD_OUT` |
| `ConcurrencyIT.concurrentMixedQuantitiesAcrossTwoBackendInstances_neverExceedCapacity` | 40 concurrent holds of 1 to 5 seats on capacity 50, split across two backend instances; accepted ≤ capacity; API = DB availability; every rejected request asked for more than remains; then all holds confirmed concurrently |
| `ExpiryIT.expiredHoldReleasesSeatsWithoutAnyUserAction` | hold expires with no user action; availability recovers; another user holds the seats; the expired hold cannot be confirmed |
| `ConcurrencyIT.sameKeyConfirmedConcurrently_returnsOneBookingToEveryCaller` | 12 concurrent confirms with one key: identical responses, one booking; same key on another hold gives 422 |
| `ExpiryIT.retryWithSameKeyReturnsOriginalBookingAfterTtlAndAfterCancellation` | replay after the hold TTL and after the booking is cancelled returns the original response |
| `ConcurrencyIT.differentKeysConfirmedConcurrently_createAtMostOneBooking` | 10 keys at once: one booking, nine 409s |
| `ConcurrencyIT.confirmRacingCancel_exactlyOneWinsAndInventoryReconciles` | 15 rounds of confirm vs cancel: exactly one wins, at most one booking, inventory reconciles |
| `ConcurrencyIT.repeatedCancellations_releaseSeatsExactlyOnce` | 6 concurrent and then sequential cancels of a hold and of a booking release seats once |
| `SecurityIT.*` | 401 without a token; signup refuses unknown roles; attendees get 403 on event creation; other users' IDs give 404 and change nothing; My Bookings shows only your rows; logout revokes; password stored as bcrypt; input validation |
| `RolesIT.*` | Organiser signup creates an organiser who can create and browse but gets 403 on hold, confirm, cancel and My bookings (inventory unchanged); attendees get 403 on create, publish and attendee lists; the 403 explains the account type |
| `OtpSignupIT.*` | Verified signup: hashed single-use codes, wrong-code lock, resend cooldown and budgets, expiry, existing accounts, concurrent verify and complete, outbox retries, role chosen at the last step |
| `PasswordResetIT.*` | Reset by code: new password, every session revoked, notice email; unknown emails get the same response and no email |
| `BookingCutoffIT.*` | Booking closes when an event starts: new holds and late confirms are refused, a hold never outlives the start, an earlier confirm still replays |
| `EventPhaseIT.*` | Events are upcoming, ongoing or completed from their real times; only upcoming events can be booked; past tickets still download |
| `EventEditIT.*` | Only the owner edits an event; booked attendees are notified; a ticket is admitted once and cannot be cancelled afterwards |
| `TicketDownloadIT.*` | The PDF carries the stored booking details, its QR code decodes to the entry code, and only the booking's owner can download it |
| `MyBookingsDatesIT.*` | My bookings carries each event's start time, or none when the event has no date |

`ExpiryIT` sets the hold TTL to 10 seconds for that test class only (`@TestPropertySource`); the app uses 120 seconds. Nothing in the tests edits timestamps to force expiry. Latest local result (3 Dec 2026): 87 tests, 0 failures, 0 errors. See `PROMPTS.md` for the recorded runs, including failures and their fixes.

---

## 3. React frontend (Visual Studio Code)

1. **File > Open Folder...** and choose the `frontend` folder.
2. Open a terminal (**Terminal > New Terminal**) and run:
```powershell
npm install
```
```powershell
npm run dev
```
3. Open **http://localhost:5173**.

`vite.config.js` proxies every `/api` request to `http://localhost:8080`, so the browser only talks to port 5173. Login returns a bearer token which `src/api.js` stores in `localStorage` and sends as `Authorization: Bearer ...` on every request. To proxy to a different backend, set `BACKEND_URL` before `npm run dev`.

Quick check: with Spring Boot running, open http://localhost:5173/signup, create an account, and you should land on the Events page. The footer links to `/privacy` and `/terms`. The browser tab shows the seat favicon.

Production build: `npm run build` writes `frontend/dist/`. The Dockerfile copies it into Spring Boot's `static/` folder so one service serves the UI and the API on the same origin.

---

## End-to-end check

1. Start MySQL, then Spring Boot (STS), then `npm run dev` (VS Code).
2. **Organiser:** at http://localhost:5173/signup choose **Organiser** and create `organiser@example.com`. You land on **My events**. Create `Intro to Spring Boot workshop`, capacity `30`, and publish it. Log out.
3. **Attendee:** sign up with **Attendee** as `user1@example.com`. Explore events shows the workshop with `30 seats available`.
4. **Hold:** open the event, set the number of seats to 2 and click **Hold 2 seats**. A ticket appears with a 2:00 countdown.
5. **Confirm:** click **Confirm booking**. The countdown is replaced by a BOOKED stamp and the booking reference.
6. **Verify in the UI:** open **My bookings**: the booking is there with 2 seats, and **Download ticket** saves its PDF. Explore events shows `28 seats available`.
7. **Verify in Workbench:** run `database/02_verify.sql`. Section 5 shows the event with `seats_booked = 2`, `available = 28`; section 7 lists the booking; section 8 the stored confirmation; section 9 returns no rows.
8. Optional: hold 1 seat and wait 2 minutes. The countdown ends, the message says the hold expired, and availability returns to 28 without any action.

---

## Guarantees G1 to G5

**Testing these with a script:** use a different attendee account for each concurrent hold. One person can have one active hold per event, of up to 10 seats, so many requests from a single account give one 201 and the rest 409 `ACTIVE_HOLD_EXISTS`. Signup is one request (`POST /api/auth/signup`), and organiser accounts cannot hold seats.

**G1. Never oversell.** Every inventory mutation (hold, confirm, cancel hold, cancel booking) runs in a Spring `TransactionTemplate` with `ISOLATION_READ_COMMITTED` (`BookingService`). Its first database action is `SELECT ... FROM events WHERE id = ? FOR UPDATE` (`Inventory.lockEvent`). InnoDB grants that exclusive row lock to one transaction at a time and keeps it until commit or rollback, so competing requests for one event run one after another. Because the lock lives in MySQL, this also holds across separate backend instances (tested with two instances). After the lock the transaction re-reads the hold or booking row it acts on. The capacity decision for a new hold is made by MySQL, not by a Java `if`: the hold is written with `INSERT INTO holds ... SELECT ... FROM events e WHERE e.id = ? AND e.capacity - <unexpired held seats> - <confirmed seats> >= ?`. If that statement inserts 0 rows the request is refused with 409. Two layers therefore protect capacity: the row lock serializes competing writers, and the conditional insert refuses any hold that would not fit.

**G2. Expired holds release seats (lazy expiry).** Releasing seats needs no background job. A hold counts only while `status = 'HELD' AND expires_at > <cutoff>`. The list and detail endpoints use `UTC_TIMESTAMP(6)` inside the single availability statement. Mutations read `SELECT UTC_TIMESTAMP(6)` in a separate statement after acquiring the event lock, and use that value for availability, for the new hold's `expires_at` (now + 120 s), and for the confirm deadline check. A request that waited on the lock past the deadline therefore cannot confirm. All timestamps are `DATETIME(6)` in UTC, and the JDBC session is pinned to UTC. An abandoned hold stops counting the instant its time passes. A small worker (`HoldExpiryWorker`) later marks expired rows `EXPIRED` for My bookings and reports; availability never depends on it.

**G3. Confirm is idempotent.** The `confirmations` table stores `user_id`, `idempotency_key`, `hold_id`, `booking_id`, and the exact response status and body, with `UNIQUE (user_id, idempotency_key)`. `bookings` has a separate `UNIQUE (hold_id)`. In one transaction: check ownership, look for a stored result (replay it, or 422 if the key belongs to another hold), lock the event, check again, then check the lifecycle, flip the hold to `CONFIRMED`, insert the booking, and insert the confirmation. Replays are checked before lifecycle state, so a retry returns the original 201 body even after the hold's TTL or after the booking was cancelled. If two transactions collide on a unique key, the loser's transaction is rolled back and the result is resolved from the committed row in a new transaction. The frontend creates one key per hold, keeps it in `sessionStorage`, and reuses it for automatic retries after timeouts and for manual retries.

**G4. Ownership on the server.** The user comes from the bearer token, looked up in MySQL on every request (`TokenAuthenticationFilter`); the role is never read from the client. Confirm and cancel check `user_id = me` before acting, and another user's IDs return 404 with no change. `/api/me/bookings` filters by `user_id = me`. Event creation requires `ROLE_ORGANISER`. `SecurityIT` checks all of this with direct API calls.

**G5. Inventory reconciles.** `available = capacity - SUM(quantity) of unexpired HELD holds - SUM(quantity) of CONFIRMED bookings`, computed by one SQL statement with one cutoff (`Inventory.AVAILABLE_AT_CUTOFF`, `EventController.SELECT_TEMPLATE`). The hold-to-booking switch happens in one transaction, so a seat is never counted as both or as neither. Cancels use guarded updates (`... WHERE status = 'HELD'` / `'CONFIRMED'`) under the event lock, so repeats release 0 seats. Tests compare API availability with an independent SQL recomputation.

## Security notes
- Passwords: bcrypt (cost 10) via Spring Security's `BCryptPasswordEncoder`; 8 to 72 characters.
- Tokens: 256-bit random, only the SHA-256 hash stored, 12-hour expiry, revoked on logout. No cookies, so no CSRF exposure.
- Responses carry a strict Content-Security-Policy, `frame-ancestors 'none'` and `Referrer-Policy: same-origin`.
- Secrets come only from environment variables. `.env` files are git-ignored; `.env.example` lists the names.
- Not yet implemented: login rate limiting. (Email codes for signup and password reset are implemented; see Email verification.)

## Deployment

Live: **https://seatkeeper.orbitqo.in** (custom domain, HTTPS; `https://seatkeeper-nine.vercel.app` also works)

Where it runs: the React app on Vercel; the API on Render's free tier in Oregon (US West), which pings its own public address every 5 minutes so it does not go to sleep (`KeepAwake`); MySQL 8.4 on Aiven's Developer plan in North America (New York), moved there from Singapore on 1 December 2026 to sit near the API (see PROMPTS.md for the load test behind that).

Staging: **https://seatkeeper-staging.onrender.com** (Render free web service built from the repo-root `Dockerfile` on branch `gates/hardening`, UI and API on one origin, database `seatkeeper_staging` in the same Aiven MySQL service with its own users). Releases are verified on staging before `main` is updated.

| Part | Host | Config |
| --- | --- | --- |
| Frontend | Vercel, root directory `frontend`, Vite preset, build `npm run build`, output `dist` | `frontend/vercel.json` forwards `/api/*` to the backend and serves `index.html` for app routes |
| Backend | Render web service (Docker, free plan), root directory `backend` | `backend/Dockerfile`; health check `/api/health` |
| Database | Aiven for MySQL (Developer plan) | Flyway applies migrations on backend startup |

Backend environment variables on Render: `DB_URL` (`jdbc:mysql://<host>:<port>/defaultdb?sslMode=REQUIRED&connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true`), `DB_USERNAME`/`DB_PASSWORD` (runtime user `sk_prod_app`: SELECT, INSERT, UPDATE, DELETE on `defaultdb` only), `FLYWAY_DB_USERNAME`/`FLYWAY_DB_PASSWORD` (migration user `sk_prod_migrator`: adds CREATE, DROP, REFERENCES, INDEX, ALTER), `DB_POOL_SIZE=15` (the Aiven server allows 46 connections in total, shared with staging), the email settings (`EMAIL_VERIFICATION_ENABLED`, `OTP_HMAC_KEY`, `MAIL_MODE`, `MAIL_FROM`, `SMTP_*`), `ORGANISER_EMAIL`, `ORGANISER_PASSWORD`, `JAVA_TOOL_OPTIONS=-XX:+UseSerialGC -XX:TieredStopAtLevel=1 -Xss512k`.

To deploy your own copy: create the MySQL database, create the Render service from `backend/` with those variables, then point `destination` in `frontend/vercel.json` at your Render URL and import `frontend/` into Vercel. The free Render plan sleeps after about 15 idle minutes. The service built from `main` keeps itself awake; if it is ever starting up, the site waits for it and says so.


### Database migrations

Flyway runs on every backend start. On the first start against an empty database it creates `flyway_schema_history`, then applies every file in `backend/src/main/resources/db/migration` in version order:

| Version | Change | Compatible with the previous release |
| --- | --- | --- |
| V1 | Core schema | n/a |
| V2 | Optional event details (date, venue, online, description) | yes, additive |
| V3 | Hold status `EXPIRED`, index for the cleanup worker | yes |
| V4 | Idempotency `operation` and `request_hash`, unique (user, operation, key) | yes after V6 |
| V5 | Event `status` DRAFT/PUBLISHED (default PUBLISHED) | yes, default keeps old inserts visible |
| V6 | `request_hash` nullable so the previous release can still confirm | yes (tested in `RollbackCompatibilityIT`) |
| V7 | `users.email_verified_at`, `email_challenges`, `enrollment_grants`, `email_outbox` | yes, additive; the previous release ignores the new tables |
| V8 | `PASSWORD_RESET` challenge purpose, `password_reset_grants` | yes; the previous release never writes reset rows |
| V9 | optional `events.category` (WORKSHOP, CODING, CONCERT, TALK, FILM or NULL); it only picks the poster artwork | yes; nullable, the previous release ignores it |
| V10 | optional `events.ends_at`, and `bookings.ticket_code` (unique, written on a ticket's first download) | yes; both nullable, the previous release ignores them |
| V11 | `bookings.checked_in_at`; `events.booking_closed_at`, `contact_email`, `contact_phone`, `updated_at`; new `notifications` table | yes; new columns are nullable and the previous release ignores the new table |
| V12 | `events.price` (rupees per seat, paid at the venue), with example prices for events that already exist | yes; defaults to 0 (free) |

Confirm what ran, in MySQL Workbench or any client:
```sql
SELECT installed_rank, version, description, installed_by, success
FROM flyway_schema_history ORDER BY installed_rank;
```
The backend log also prints `Successfully applied N migrations to schema ..., now at version vN`.

Least privilege: set `FLYWAY_DB_USERNAME`/`FLYWAY_DB_PASSWORD` to a user with schema rights, and `DB_USERNAME`/`DB_PASSWORD` to a user with only `SELECT, INSERT, UPDATE, DELETE`. Staging (`sk_staging_migrator`, `sk_staging_app`) and production (`sk_prod_migrator`, `sk_prod_app`) both run this way.

### Release and rollback
1. Push to `gates/hardening`; CI runs and staging redeploys. Check `/api/health` and run the smoke test against staging.
2. Fast-forward `main` to the verified commit and push. Render (backend, root `backend/`) and Vercel (frontend, root `frontend/`) deploy `main`.
3. Smoke test https://seatkeeper.orbitqo.in.
4. Rollback: revert `main` to the previous commit and push. Migrations are kept compatible with the previous release, so no database restore is needed.

### Backups and restore
Aiven takes a full backup daily (Developer plan; forking is not available on this plan). The restore procedure was tested on 29 Nov 2026: `mysqldump --single-transaction --set-gtid-purged=OFF --no-tablespaces` of production, restored into `seatkeeper_staging` by feeding the file to `mysql` on stdin, then row counts compared per table (all 7 matched).

The root `Dockerfile` builds a single container (frontend served by Spring Boot). It is what staging runs.
