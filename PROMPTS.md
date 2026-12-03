# PROMPTS.md

How I built this project with Claude Code: what I asked for, where its output was wrong or incomplete, how each problem was found and fixed, and how I checked the fix. I kept this log while working and rewrote it in my own voice on 28 Nov 2026; the facts, dates and test results are unchanged.

## How I worked

- I wrote the brief (stack, user flows, the G1 to G5 database guarantees, the tests I wanted, design rules and launch rules) and asked Claude Code to generate the MySQL schema, the Spring Boot backend, the integration tests and the React frontend from it, in that order, with the booking guarantees tested before any UI work.
- I set up the local environment myself: MySQL Server and Workbench, the database user, Spring Tools for Eclipse and VS Code.
- I ran the app, did the end-to-end booking check by hand, compared the UI with MySQL Workbench, and ran the MySQL test suite.
- When something failed I brought the actual error back and had it diagnosed. A fix only counted as done once the test that covers it passed.
- I reviewed the UI against my design rules and asked for changes where it did not meet them.

## Prompts I used

### 1. The brief (27 Nov 2026)
My full project brief: React + Vite, Spring Boot with Spring Security and Spring JDBC, MySQL 8 with Flyway, Maven, JUnit tests against real MySQL; the seven user flows; guarantees G1 to G5; the list of MySQL tests; design rules; launch requirements. I asked for the code in three sections (MySQL Workbench, Spring Tools for Eclipse, VS Code) with file paths, setup steps and an end-to-end check, "also give with commands to run".

### 2. Local setup problems (27 Nov 2026)
Running the backend for the first time, I hit two database errors and pasted the console output each time:
- `Found non-empty schema(s) seatbook but no schema history table`. My existing `seatbook` schema already had tables in it, so Flyway refused to migrate. I created a separate `seatkeeper` database and pointed the app at it with the `DB_URL` variable instead of dropping anything.
- `Access denied for user 'seatbook_app'@'localhost' to database 'seatkeeper'`. The new database had no grant for the app user. I ran the `GRANT` as root and the app started, with Flyway applying V1.
- While promoting my account to organiser I wrote the UPDATE wrongly (my name in the `role` column). MySQL rejected it with `Check constraint 'ck_users_role' is violated`, which confirmed the CHECK constraint works. I corrected it to `role = 'ORGANISER'`.

### 3. UI restyle (28 Nov 2026)
"i want to change frontend to something like realistic ui with glassmorphism and claymorphism effects", then a restatement of my design rules: no purple gradients, pill-shaped buttons, fake reviews or metrics, vague hero text, emoji icons, em dashes, over-the-top animation, AI-slop photos or copy, cursor animation or fake counters; no launch before a custom domain, favicon, no "Made with AI" tag, and Privacy and Terms pages.

Result: `frontend/src/styles.css` rewritten with glass panels (translucent, blurred) and clay controls (soft raised and pressed shadows) in blue, teal and sand only; corner radii 6 to 18 px; solid fallbacks for browsers without blur and for reduced transparency; motion limited to a 1 px button lift. A seat meter per event using `<progress>` with the real capacity and availability (an inline style would be blocked by the production Content-Security-Policy). The first version's background was too pale for the glass to show, so it was strengthened.

Checks: a scan of all 52 source files found no em or en dashes, no emoji, no purple hues, no pill radii and no "Made with AI" text. Checked in a browser: signup, events with the meter, a live hold with countdown, cancel (back to 28 of 30), My bookings. At 375 px wide there is no horizontal scroll and keyboard focus shows a solid amber outline. `npm run build` succeeded. A throwaway account `ui-check-7f3a@example.test` was created in my local database for this check.

### 4. Logo (28 Nov 2026)
- "remove this icon and keep something realistic": I did not like the flat block chair. It was redrawn as a shaded auditorium seat. Its first version had stitch lines that formed a cross, which was changed to vertical stitching.
- I then suggested two reference images. The first was a watermarked Adobe Stock preview (a hand holding a ticket) and the second was the logo of Seated, a real ticketing company. Neither could be used: one is licensed stock and the other is another company's trademark. An original line drawing of a hand holding a ticket was made first; I then settled on an original flat mark that fits the UI: a light ticket with side notches on the app's blue tile, with a seat cut out of its centre. Checked at 256, 32 and 16 px and in the header.

### 5. Official problem statement (28 Nov 2026)
I pasted the official problem statement to check the app against it. Every flow and guarantee was already implemented and tested, but G1 says the guarantee must come from the database, "not an `if` check in application code". The hold path locked the event row with `SELECT ... FOR UPDATE` (an accepted method) but then decided "does it fit?" with a Java `if` inside the lock. `BookingService.createHold` now inserts with `INSERT ... SELECT ... WHERE capacity - held - booked >= :n`, so MySQL makes the decision and 0 rows inserted means refused. Verified by test run 5.

### 6. Product upgrade brief (29 Nov 2026)
I asked for SeatKeeper to be upgraded into a production-ready product in five phases (professional UI on the OrbitQo navy/teal brand, email OTP signup and recovery, booking hardening, organiser and attendee features, operations), starting by inspecting the repo and running the existing build and tests.

What was done first: baseline run (15/15 tests, frontend build, live domain checks), a flow trace from UI to database, and Phase 1 on a separate branch `upgrade/phase-1-ui` so production stays untouched. Phase 1 added an additive Flyway migration `V2__event_details.sql`, an organiser endpoint, and a rebuilt UI. Details, verification and the plan for Phases 2 to 5 (with what blocks each) are in `docs/UPGRADE.md`.

Problem caught during browser testing: the "Forgot password?" link sat between the email and password fields, so keyboard users tabbed through it mid-form. Moved below the password field; re-checked tab order.

### 7. Compliance brief for the Snovasys challenge (29 Nov 2026)
I gave a stricter brief with a fixed priority: pass the four hard gates on real MySQL first, then verify the deployment and deliverables, then UI and verified email signup, then extras. It also requires small reviewable commits, staging before production, and a backup and tested restore before migrating production data.

Where the AI went wrong: before this brief it had built the UI first, put it in one large commit, and pushed it straight to production (`1997df8`) without staging or a confirmed backup. Its rewrite of My Bookings also dropped the list of expired and cancelled holds. When I asked whether the work complied, it listed these gaps itself.

Correction: production rolled back to the previous release, keeping only the additive `V2__event_details.sql` file so the repository matches any database where V2 already ran. Before pushing the rollback, the pre-Phase-1 code's full suite was run against a database already at V2: 15/15 passed and Flyway reported "Successfully validated 2 migrations", so the old release starts cleanly whether or not production ran V2. The Phase 1 UI stays on branch `upgrade/phase-1-ui` and will return through staging after the hard-gate work, with the My Bookings regression fixed.

Hard-gate work on branch `gates/hardening`, one commit per item:
- `70b0b01` G2: V3 `EXPIRED` status and a lock-safe cleanup worker (`HoldExpiryWorker`).
- `dcf3560` G1: bounded deadlock retry, 100-vs-10 and mixed-load tests with a MySQL invariant sampler.
- `110bcbb` G3: V4 request fingerprint and operation scope for idempotency records.
- `b268816` Fairness limits (10 seats per hold, one active hold per user per event) and V5 draft/publish lifecycle.
- `dedeac2` ESLint, react-router security upgrade, open-redirect guard.
Design and policy: `docs/BOOKING.md`.

### 8. Staging, restore test and promotion (29 Nov 2026)
I connected Claude in Chrome and asked for the pending work to be finished, with my approval for anything sensitive. I chose to keep staging on MySQL in the existing Aiven service (Supabase is PostgreSQL only).

- CI on GitHub for `gates/hardening` (`39851af`): frontend lint/build/audit, backend tests on MySQL 8.0 (2m 49s), gitleaks "No leaks detected". All passed.
- Production database: Aiven MySQL 8.4.11, Developer plan on trial credit, daily full backups (28 and 29 Nov). Forking is not available on this plan, so the restore test used a logical dump.
- Staging: database `seatkeeper_staging` in the same service, with two users: `sk_staging_migrator` (schema rights on staging only) and `sk_staging_app` (SELECT/INSERT/UPDATE/DELETE on staging only). Copied login tokens were deleted from staging.
- Restore test: production dumped with mysqldump and restored into staging as the migrator user. Row counts matched on all 7 tables (users 9, events 1, holds 5, bookings 4, confirmations 4, auth_tokens 9, flyway_schema_history 2). The dump file was deleted.
- Upgrade test: the staging service (Render, free, `gates/hardening`, root Dockerfile, same-origin UI and API) applied V3, V4 and V5 to that copy, installed by `sk_staging_migrator`. Data preserved; all confirmations got fingerprints.
- Smoke test on https://seatkeeper-staging.onrender.com: 27 of 27 checks passed (UI and CSP, SPA deep link, 401, roles, draft/publish, hold with 120 s TTL, duplicate and over-limit holds refused, cross-user confirm/cancel/booking denied with inventory unchanged, idempotent replay, 409 on a new key, My Bookings isolation, cancel releases 2 then 0). The cleanup worker marked the expired hold EXPIRED on its own.

Problems hit along the way, all in my tooling rather than the app: the clipboard copy only worked when I clicked it myself (the extension's clicks cannot write to the Windows clipboard); one DNS lookup to Aiven failed once and the script stopped safely; the first restore failed because the MySQL client does not run `source <file>` inside `-e` (fixed by feeding the file on stdin), and that script had hidden the error message, so it now prints errors; a smoke-test check used PowerShell's read-only `$home` variable. Render's form preselected a $7/month plan and Aiven's a $220/month plan; both were changed or cancelled before anything was created.

### 9. UI redesign on the hardened release (29 Nov 2026)
"continue with the UI redesign". Built on `gates/hardening` in small commits, verified locally, on staging and in CI before any production change.
- `1459bf4` Events API search, date range and pagination (`EventSearchIT`).
- `d965727` Organiser attendee search and CSV export, own events only, CSV formula-injection guard (`AttendeeExportIT`).
- `0beaedb` UI: OrbitQo design system, shared auth layout, events with filters and pagination, event details with the 10-seat limit and one-hold note, My Bookings with the expired and cancelled holds list restored (the Phase 1 regression), organiser drafts and publish, attendee search and CSV download, Privacy and Terms updated for organiser access and hold limits.
- `ed5a457` CI fix (problem 12).
Checks: backend 43/43; lint clean; build; design-rule scan clean; local browser run of login, organiser publish, attendee search and CSV, events search and date filters, empty state, date-range validation, pagination (12 events: pages of 10 and 2), hold, one-hold note, cancel, My Bookings past holds; no horizontal overflow on 6 pages at 360, 720 and 768 px; logical tab order; staging serves the new UI with no console errors under the production Content-Security-Policy; staging smoke 27/27.

### 10. Verified email signup (29 Nov 2026)
"continue with email OTP signup". Built behind a flag that is off everywhere, so the one-step signup judges use keeps working until real email delivery is verified.
- `62aa446` Backend: V7 tables, hashed single-use codes, attempt and send limits, single-use enrollment token, transactional email outbox with retries, SMTP/file/disabled senders, legacy signup refused when the flag is on (`OtpSignupIT`, 9 tests).
- `1e35d21` UI: the signup page asks the server which flow is on; the verified flow has three steps with a one-time-code input, resend countdown and Change email.
Checks: backend 52/52; lint clean; build; local browser run with the flag on and `MAIL_MODE=file`: code sent to the file outbox, wrong code shows "4 attempts left", right code moves to the password step, account created and signed in, database shows the user verified, outbox row SENT and the challenge consumed.
CI runs #40 and #41 passed (lint, build, audit, 52 tests on MySQL 8.0, secret scan). Staging migrated to V7, reports `emailVerification: false`, returns 404 on `/api/auth/signup/start`, and the staging smoke test with the one-step signup passed 27 of 27.
Blocker, recorded on purpose: there is no email provider account or SMTP key yet, and the orbitqo.in DNS has no DKIM/DMARC for a sender. Until those exist and a real code arrives in a real inbox, `EMAIL_VERIFICATION_ENABLED` stays false on staging and production.

### 11. Email provider (29 Nov 2026)
"set up the email provider for OTP". I chose Resend (free tier, SMTP). I created the account and the sending domain `otp-notify.orbitqo.in` myself; Resend added its DNS records at GoDaddy. I created a sending-only API key and kept it out of the repository and the chat.
Real delivery test from this computer through `smtp.resend.com:2587`: signup start for a Gmail address, outbox row SENT after 21 s on the first attempt, the code arrived and `/api/auth/signup/verify` accepted it.
The test email landed in the Gmail inbox, not spam.
Staging, with verification switched on (`EMAIL_VERIFICATION_ENABLED=true`, Resend over port 2587 from Render):
- Signup for an address that already had a staging account sent the "you already have an account" email (SENT in 4 s) and showed the same screen as a new signup.
- Signup for a new address: code email SENT in 8 s, first attempt; the code from the inbox was accepted in the browser, the password step created the account and signed in; the user row has `email_verified_at` set and the challenge is consumed after 1 attempt.
- The old one-step `POST /api/auth/signup` now returns 403 `VERIFICATION_REQUIRED`.
- Smoke test updated for verification mode. It reads `/api/auth/config`; with verification on it logs in with long-lived smoke accounts (`smoke-a`, `smoke-b`, `smoke-org` at `seatkeeper-smoke.test`; passwords only in a local file outside the repo) instead of signing up, checks that one-step signup returns 403 and that `/signup/start` rejects a malformed email with 400, and never starts a real signup, so no code email goes to a made-up address. It first cancels any hold or booking an aborted run left on those accounts. Staging accounts were inserted with bcrypt hashes; production accounts were created through the one-step signup while verification was still off there. Results: staging (verification on) 29 of 29, production (verification off) 24 of 24.
- The Resend key and HMAC key were visible unmasked in a Render screenshot during setup, so they are in my local session transcript; the staging Resend key is to be replaced.

### 12. Password reset, owner details (30 Nov 2026)
"complete all". Password reset by emailed code, built on the signup code machinery.
- `6b27028` Backend and V8: start (a code only if the account exists, same response either way), verify (single-use reset token), complete (new password, every session revoked, email marked verified, "password changed" notice). `PasswordResetIT`, 5 tests.
- `c9483c9` UI: the forgot-password page runs the three steps when the server allows reset, otherwise it points to support.
- `37d55d4` Privacy, Terms and Support name the operator (K. Mahitha Mohan, an individual), contact support@orbitqo.in, Indian law and the DPDP Act 2023, deletion within 30 days of a request; the Privacy page lists Resend and says what is stored for email codes.
Checks: backend 57/57; CI runs #51 and #52 passed; local browser reset with the file outbox (old password 401, new 200, notice email written); staging smoke 29/29; real reset on staging: code from the Gmail inbox accepted, new password set, "password changed" email SENT, old password 401, new 200.

### 13. Two account types (30 Nov 2026)
Judges could not create events, because organiser access was only granted on the server. My idea: two account types chosen at signup, where organisers have only organiser functions and attendees only attendee functions. I kept read-only browsing for organisers because the brief says anyone signed in can list events.
- `c16e42a` Backend: signup and verified signup take `ATTENDEE` (default, stored as `USER`) or `ORGANISER`; any other value is 400 `INVALID_ROLE`. Hold, confirm, cancel and My bookings are attendee-only in the security rules. `RolesIT` (4 tests), `SecurityIT` and `OtpSignupIT` updated.
- `ad3090c` UI: account-type choice on signup; organisers land on My events and see View event instead of Book; the event page is read-only for organisers and skips the My bookings call (which would now be 403); route guards send each type to its own home; Terms, Support and README updated.
Checks: backend 63/63; CI #68 passed; local browser run of both sign-ups, organiser browsing, the read-only event page, both route redirects, and a direct organiser hold refused with 403; staging: organiser hold and My bookings 403, smoke 29/29.

## Where the AI output was wrong or incomplete

| # | What was wrong | How it came to light | Fix | How it was verified |
| --- | --- | --- | --- | --- |
| 1 | The build assumed Maven was installed; my machine had no `mvn` on PATH. | First build attempt. | Built with the Maven bundled in Spring Tools, and added the official Maven wrapper (`backend/mvnw.cmd`) so the repo builds without a Maven install. | `compile` and `test-compile` ended in `BUILD SUCCESS`; every later test run used `mvnw.cmd`. |
| 2 | The first `HoldPanel` reported a non-retryable confirm error (such as `HOLD_EXPIRED`) by refreshing the list with no message, and the refresh removed the hold together with its error. | Caught in review before it was run. | The error text is passed to the page and shown after the refresh. | Code review only. Not yet exercised in a browser. |
| 3 | The test classes were named `*IT.java`, which Maven Surefire skips by default, so `mvn test` would have reported success without running them. | Caught in review before the first run. | Added `<includes>` for `**/*IT.java` in `pom.xml`. | Every test run below ran all three classes (15 tests). |
| 4 | The two-instance concurrency test set the second app's port with `SpringApplicationBuilder.properties("server.port=0")`. Those are low-priority defaults, overridden by `server.port=${PORT:8080}`, so it tried port 8080. | My test run 1 failed with `PortInUseException` because my STS copy of the app was on 8080. I pasted the output. | Pass the port as a command-line argument, `.run("--server.port=0")`, which outranks `application.properties`. | Run 2: `ConcurrencyIT` 6/6 passed with my STS app still on 8080. |
| 5 | `ExpiryIT` used a 3-second hold TTL, too short for a slow moment on my machine. A hold expired before the next assertion. | Run 2 failed: `expected: 0L but was: 2L` at `ExpiryIT.java:47`. The booking logic was right; the test window was too tight. | Test TTL raised to 10 s (`ExpiryIT.TTL_SECONDS`), sleeps are TTL + 1 s. Production TTL stays 120 s. | Runs 3, 4 and 5: `ExpiryIT` 3/3 passed. |
| 6 | The hold capacity check was a Java `if` inside the row lock, which the official G1 wording rules out. | My review against the official problem statement (prompt 5). | Conditional `INSERT ... SELECT` so MySQL decides. | Run 5: 15/15 passed. |
| 7 | Making new events DRAFT by default (needed for the publish flow) would have silently broken the current UI: its Create event form has no publish step, so an organiser's new event would never appear. | Caught in review before committing `b268816`. | The current form sends `publish: true`; the redesigned UI will add a real Publish action. | `npm run build` passed; `PublishIT` covers both create paths. The form itself was not re-tested in a browser on this branch. |
| 8 | The one-active-hold limit changed an assumption in an existing test: `SecurityIT` held twice on the same event for one user. | First reasoning pass over the existing tests before running them. | Test reordered to confirm the first hold before taking the second. | Full suite 34/34 (run G4 below). |
| 9 | The router version chosen at the start, `react-router-dom` 6.28.0, has high-severity advisories (GHSA-2w69-qvjg-hvjx, GHSA-2j2x-hqr9-3h42). | The new CI step `npm audit --omit=dev --audit-level=high`, run locally. | Upgraded to 6.30.6 (same major). The remaining moderate open-redirect advisory (GHSA-wrjc-x8rr-h8h6, fix only in v7) applies to the post-login return path, so `safeReturnPath` now accepts only plain same-site paths. | `npm audit` shows no high or critical issues; 8 return-path cases pass (`//evil.com`, `/\evil.com`, `https://...` and encoded forms fall back to `/events`); lint and build pass. |
| 10 | V4 made `confirmations.request_hash` NOT NULL. The previous release does not write that column, so rolling production back after V4 would have broken every confirmation. | My own rollback review before asking to promote to production. | V6 makes the column nullable; the new code always writes it and treats NULL (a previous-release row) as a match on hold id. V4 itself was not edited because it had already run on staging and test databases. | `RollbackCompatibilityIT` replays the previous release's exact SQL for confirm and event creation against the new schema; full suite 36/36. |
| 11 | `ExpiryCleanupIT` assumed a 10 s hold would still be active after a sweep. The sweep covers every event in the shared test database, so on one run it took longer than 10 s and correctly expired that hold. | Full-suite run after V6 (1 failure: expected HELD, was EXPIRED). | The assertion now checks that status matches the hold's real deadline and that no past-deadline HELD rows remain. | Full suite 36/36. |
| 12 | The separate-Flyway-user change (`9b3ac02`) made Flyway fall back to the raw `DB_USERNAME`/`DB_PASSWORD` variables. CI sets only `TEST_DB_*`, so every CI run from #2 to #34 failed at startup ("Access denied"), while local runs passed because this machine has `DB_PASSWORD` set. I also reported "CI passed for the earlier push" when asking to promote to production; only run #1 had passed, and the later runs were never checked. | Opening GitHub Actions in Chrome during the UI redesign: runs #2 to #34 all red. Reproduced locally by unsetting `DB_*` and setting only `TEST_DB_*`. | Flyway now falls back to `spring.datasource.username/password` (whatever is in effect), not to `DB_*`. Staging sets `FLYWAY_DB_*` explicitly and production sets neither, so neither changes. Lesson: read CI results, not just trigger them. | Full suite 43/43 with only `TEST_DB_*` set; GitHub Actions run #35 (`ed5a457`) passed in 2m 45s: lint, build, audit, 43 tests on MySQL 8.0, secret scan. |
| 13 | `OtpService` read the last send time as a list and took `findFirst()`; for an email with no earlier codes `MAX()` returns one row holding NULL, and `findFirst()` throws a NullPointerException on a null element. | First `OtpSignupIT` run (500 on the first signup start). | Switched to `queryForObject`, which returns null for that row, and handled null as "no previous send". | `OtpSignupIT` 9/9, full suite 52/52. |
| 14 | The email tests used a 6-second code lifetime, a 2-second cooldown and `Thread.sleep`. On this machine a Spring context took 38 s to start and single requests sometimes stalled, so codes expired mid-test (`CODE_EXPIRED` instead of `TOO_MANY_ATTEMPTS`). A simulated mail outage could also land on an email left over from an earlier test. The new reset tests also used fixed client IPs, which hit the hourly IP limit from the previous run's rows. | Full-suite runs after adding password reset: failures in different tests on each run; per-test timings showed 11 to 30 s for tests that normally take under 1 s. | Tests no longer sleep: cooldowns and expiry are moved with SQL against the database clock, code lifetime in tests is 60 s, every test first delivers leftover emails and resets the outage counter, and client IPs are random. | Both email classes together twice, then the full suite 57/57; CI #51 passed. |

## Manual check

27 Nov 2026, on my machine (MySQL 9.6, Spring Boot from STS on 8080, Vite on 5173): I signed up, promoted my account to organiser in Workbench, created a 30-seat workshop, signed up a second user, held 2 seats and confirmed them. Workbench showed capacity 30, on_hold 0, booked 2, and one CONFIRMED 2-seat booking for the second user, matching the UI.

## Test runs

All runs: local MySQL 9.6, database `seatbook_test`, command `cd backend; $env:DB_PASSWORD = "..."; .\mvnw.cmd test`.

| Run | Date | Result | Notes |
| --- | --- | --- | --- |
| 1 | 28 Nov 2026 | `Tests run: 15, Failures: 0, Errors: 1` BUILD FAILURE | My run. Two-instance test hit port 8080 (problem 4). The other 14 passed. |
| 2 | 28 Nov 2026 | `Tests run: 15, Failures: 1, Errors: 0` BUILD FAILURE | `ConcurrencyIT` 6/6 passed. `ExpiryIT.expiredHoldReleasesSeatsWithoutAnyUserAction` failed on timing (problem 5). |
| 3 | 28 Nov 2026 | `Tests run: 15, Failures: 0, Errors: 0, Skipped: 0` BUILD SUCCESS (1:21 min) | ConcurrencyIT 6, ExpiryIT 3, SecurityIT 6. |
| 4 | 28 Nov 2026 | `Tests run: 15, Failures: 0, Errors: 0, Skipped: 0` BUILD SUCCESS (1:59 min) | Repeat of run 3, unchanged code, to check the concurrency tests are stable. |
| 5 | 28 Nov 2026 | `Tests run: 15, Failures: 0, Errors: 0, Skipped: 0` BUILD SUCCESS (1:44 min) | After the conditional `INSERT ... SELECT` change (problem 6). |

What the passing runs cover: G1 last-seat race and mixed-quantity concurrency across two backend instances; G2 expiry releasing seats with no user action and blocking a late confirm; G3 concurrent same-key replay, replay after the TTL and after cancellation, key reuse rejected, different keys giving one booking; G4 401 without a token, 403 for non-organisers creating events, 404 for other users' IDs, My Bookings showing only my rows; G5 API availability matching an independent SQL recomputation, confirm-vs-cancel races, and repeated cancellations releasing seats once.

## Production check (28 Nov 2026)

Deployment: frontend on Vercel (https://seatkeeper-nine.vercel.app), backend on Render (https://seatkeeper-api.onrender.com, Docker, free plan), database on Aiven MySQL (free plan). Vercel forwards `/api/*` to Render through `frontend/vercel.json`.

Checked from a script against the live Vercel URL, with throwaway `example.test` accounts:
- `GET /api/health` through Vercel: 200 `{"status":"ok"}`. Direct load of `/events`: 200 with the app and the Content-Security-Policy header. Favicon served as `image/svg+xml`.
- Without a token, `GET /api/events`: 401. Signup returned role `USER`; login and `/auth/me` worked; a regular user creating an event got 403.
- On the workshop I created as organiser (capacity 25, 22 available at the start): hold of 2 seats returned `expiresAt` exactly 120 s after `serverTime`; availability went 22 to 20. Confirm with an `Idempotency-Key`: 201, `Idempotent-Replayed: false`. Same key again: 201, `Idempotent-Replayed: true`, identical body (booking #2). A new key on the same hold: 409. A second user cancelling that booking: 404. My Bookings showed booking #2 for the owner and nothing for the second user. Availability stayed 20 after confirm. Cancelling the booking twice released 2 seats, then 0; availability back to 22.

## Test runs on the upgrade branch

| Run | Date | Result | Notes |
| --- | --- | --- | --- |
| U0 | 29 Nov 2026 | `Tests run: 15, Failures: 0, Errors: 0` BUILD SUCCESS | Baseline on `main` before changes |
| U1 | 29 Nov 2026 | `Tests run: 17, Failures: 0, Errors: 0` BUILD SUCCESS | V2 migrated `seatbook_test`; new `EventDetailsIT` |
| U2 | 29 Nov 2026 | `Tests run: 17, Failures: 0, Errors: 0` BUILD SUCCESS | After adding event dates to My Bookings |
| R1 | 29 Nov 2026 | `Tests run: 15, Failures: 0, Errors: 0` BUILD SUCCESS | Pre-Phase-1 code (`899c132`) against a database already at V2, before pushing the rollback |
| G1 | 29 Nov 2026 | `Tests run: 18, Failures: 0, Errors: 0` BUILD SUCCESS (3:18) | After G2 commit; V3 migrated; DeadlineIT outcomes confirmed=6 expired=1 |
| G2 | 29 Nov 2026 | `Tests run: 5, Failures: 0, Errors: 0` BUILD SUCCESS | `LoadIT` + `InventoryTransactionsTest`: 100v10 granted 10, SOLD_OUT 90, sampler max used 10 over 152 samples; mixed load max used 30 of 30 over 1075 samples |
| G3 | 29 Nov 2026 | `Tests run: 12, Failures: 0, Errors: 0` BUILD SUCCESS | `IdempotencyIT`, `ConcurrencyIT`, `ExpiryIT` after V4 (backfill checked on all existing rows) |
| G4 | 29 Nov 2026 | `Tests run: 34, Failures: 0, Errors: 0, Skipped: 0` BUILD SUCCESS (4:42) | Full suite after fairness and publish; V5 migrated |

## Production release (29 Nov 2026)

I approved promoting the staging-verified build. `main` fast-forwarded from `aeb6e71` to `425ae2c` and pushed.
- Vercel: production deployment `425ae2c` Ready; the live bundle contains the new code (publish on create, return-path guard).
- Render: log line `Successfully applied 4 migrations to schema defaultdb, now at version v6`; the cleanup worker then logged `hold_expiry_sweep expired_holds=1 events=1`.
- Smoke test on https://seatkeeper.orbitqo.in: 23 of 23 checks passed (UI and CSP, SPA deep link, 401 without token, USER role on signup, 403 on event creation, hold with 120 s TTL, availability 20 to 18, duplicate and over-limit holds refused, cross-user confirm/cancel/booking denied with inventory unchanged, idempotent replay, 409 on a new key, My Bookings isolation, cancel releases 2 then 0, availability back to 20).
- Throwaway accounts created by these checks are named `prod-check-...@example.test` and `smoke-...@example.test`.

## Production release: UI redesign (29 Nov 2026)

I approved promoting the redesign. `main` fast-forwarded from `d7be9af` to `ad50c8b`. No database migration in this release.
- The new UI (title "SeatKeeper by OrbitQo") was served within seconds of the push; the backend with search and attendee endpoints within 28 s.
- Production smoke test: 23 of 23 passed (same checks as the previous release; availability back to 20 afterwards).
- New endpoints in production: event list returns `total`; search "spring" finds the workshop; an attendee gets 403 on the attendee list; `size=99` gets 400.
- Browser on https://seatkeeper.orbitqo.in: signup through the new form landed on Events; events list and event page render; no horizontal scroll at 360 px; no console errors under the Content-Security-Policy.

## Production release: email verification code, switched off (29 Nov 2026)

I approved promoting it. `main` fast-forwarded from `1e0365a` to `caeb42d`.
- Render log: `Successfully applied 1 migration to schema defaultdb, now at version v7`. Backend live about 150 s after the push; Vercel served the new bundle.
- `/api/auth/config` returns `emailVerification: false`; `/api/auth/signup/start` returns 404; the signup page shows the one-step form.
- Production smoke test: 23 of 23 passed (availability back to 20 afterwards).
- No fresh dump was taken before this migration: V7 only adds a column and new tables, the previous release ignores them, and Aiven's daily backup is in place.

## Production: email verification switched on (29 Nov 2026)

I approved switching it on. No code change: only Render settings on `seatkeeper-api` (a separate production Resend key and its own `OTP_HMAC_KEY`). The setting names were checked in the page; values were not displayed.
- Production reported `emailVerification: true` within about 15 s of the deploy finishing.
- Production smoke test with verification on: 25 of 25 (one-step signup refused with 403, bad email refused with 400, smoke accounts log in, all booking checks, availability back to 20).
- Real signup on https://seatkeeper.orbitqo.in: the code reached the Gmail inbox and was accepted; I stopped at the password step because a real account's password is the owner's to choose.
- The exposed staging key was replaced: a new staging Resend key and a new staging `OTP_HMAC_KEY` were saved (Render's import added them as extra rows, so I deleted the old rows before saving and checked the kept key's prefix against Resend's list). A staging "account exists" email then went out on the first attempt. The old staging key is to be deleted in Resend.

## Production release: password reset and owner details (30 Nov 2026)

`main` fast-forwarded from `4f16ce7` to `7901668`.
- Render log: `Successfully applied 1 migration to schema defaultdb, now at version v8`. Production reports `passwordReset: true`; the new pages (operator details, Resend listed) are served.
- Production smoke test: 25 of 25. A reset request for an address with no account returns the normal 202 response and sends nothing.
- From now on, real-delivery tests use the owner's own Gmail inbox.

## Production database users and admin password rotation (30 Nov 2026)

Production used the Aiven admin account (`avnadmin`) for everything. Now:
- `sk_prod_app` (runtime): SELECT, INSERT, UPDATE, DELETE on `defaultdb` only. Checked directly: it reads rows, is denied CREATE TABLE, and is denied the staging database.
- `sk_prod_migrator` (Flyway at startup): the same plus CREATE, DROP, REFERENCES, INDEX, ALTER on `defaultdb` only, matching the staging migrator.
- Passwords are random, 32 characters, generated locally and never displayed; the owner pasted them into Render.
- My first save in Render did not take effect, and I did not check straight away; the second save was confirmed by Render's "Updated environment variables" notice. After the switch, MySQL showed 5 connections from `sk_prod_app` and none from the app as `avnadmin`. Production smoke test: 25 of 25.
- With nothing else using it (staging runs as `sk_staging_app`), the `avnadmin` password was reset in the Aiven console; the old password is now refused (`Access denied`), and my temporary copy was deleted.

## Production release: dark theme (30 Nov 2026)

I asked for a dark restyle (near-black page, graphite cards, brushed-silver primary actions, glass only on the sticky header and dialogs, restrained clay buttons, status colours always paired with text). `404ecea` changes `styles.css` (new tokens, every component restyled once, date inputs now styled) and a few components: the hold panel groups seats, time left and Confirm booking; an expired hold offers "Hold seats again"; sold-out events show a disabled booking button; Cancel is secondary.
Checks: lint and build; every text and control colour pair passes WCAG AA (lowest 5.3:1, checked with a script); local browser run of login errors, events list with a wrapped title and a sold-out event, hold, urgent timer, expiry and recovery, confirm, My bookings (active, confirmed, expired), the cancel dialog and organiser validation; no horizontal scroll and 44 px minimum tap targets at 360 and 768 px; CI #61 passed; staging smoke 29/29. `main` fast-forwarded from `e1e945f` to `404ecea`; production serves the new stylesheet with no console errors, and the production smoke test passed 25/25.
Found during the check: My bookings always showed "Date to be announced" because `/api/me/bookings` did not return event dates, so every booking also counted as upcoming. Fixed in `927085f` (bookings carry `startsAt`, left out when the event has no date; `MyBookingsDatesIT`). Backend 58/58, CI #65, staging returned dates on all 3 test bookings and passed 29/29; after I approved the deploy, Render showed `927085f` live and the production smoke test passed 25/25. The one production event has no date, so its bookings still correctly read "Date to be announced".

## Production release: two account types (30 Nov 2026)

I approved the deploy. `main` fast-forwarded from `927085f` to `5248830`; Render showed the deploy live at 6:06 PM, production refuses an unknown role with `INVALID_ROLE`, and the signup page offers the account type.
- The first production smoke run passed only 12 of 25. It started the moment the first request reached the new instance, so it most likely overlapped Render switching traffic between instances, but I did not keep that run's output, so the cause is not proven. The production log shows no errors for that hour. Two later full runs passed 25 of 25, both events reconcile (TechFest 2026: 200 of 200 available; the workshop: 20 of 25, unchanged), and the smoke accounts were left with no holds or bookings. Lesson: wait for Render's "Deploy live" event, not the first new-code response, and keep the full output of every run.

## Gaps B and C: scripted signup and a tool-neutral README (30 Nov 2026)

- B: a test script cannot read an emailed code, so with signup codes on it could not create the accounts needed to race for seats. `54134be` gives password reset its own switch (`PASSWORD_RESET_ENABLED`, defaulting to the signup switch), each flow returning 404 when off; `SignupCodesOffResetOnIT` covers codes off with reset on. Adding that test context hit MySQL's 151-connection limit locally ("Too many connections"), because every cached test context kept a 30-connection pool open; idle test pools now shrink to 2 connections (CI's MySQL has the same limit). Backend 64/64, CI #73. On production I deployed the code first (behaviour unchanged, Render "Deploy live" 7:15 PM), then set `EMAIL_VERIFICATION_ENABLED=false` and `PASSWORD_RESET_ENABLED=true` (live 7:18 PM): config reports codes off and reset on, smoke 24/24 on the one-step signup path, scripted organiser and attendee signups work, and reset still answers. To switch codes back on after judging, set `EMAIL_VERIFICATION_ENABLED=true` again.
- C: `eade1b7` adds a Quick start that needs only JDK 21, Node 22 and MySQL 8. I followed it word for word from a fresh clone of the repository: `./mvnw spring-boot:run` started (schema up to date), a fresh `npm ci` and `npm run dev` served the app on 5173 with `/api` forwarded, and an organiser signup, create and publish, attendee signup, hold of 2, confirm and an organiser hold refused (403) all worked through that address. Not verified on this machine: the admin step that creates a brand-new database (no MySQL admin login here; a fresh database with every migration is what CI builds on each run) and the Docker commands (Docker is not installed; the same Dockerfile is what Render builds for staging).
- Correction to the earlier note on the second smoke blip after `5033362`: Render did not redeploy production for that commit at all, because the production service only builds when files under `backend/` change. So the failure was not a server switch-over; the same minute this machine could not resolve github.com, so a local network problem is the likely cause. Lesson: check Render's event list before assuming a deploy happened.

## Load test, database region and connection pool (30 Nov to 1 Dec 2026)

I asked for a load test before deciding where to host. Staging only, from this machine, with 50 test attendees inserted directly into the staging database: (A) 50 attendees race for 10 seats at the same instant; (B) 50 attendees each hold 2 seats and confirm on a 100-seat event; (C) 100 simultaneous event-list reads.

| | First run | After the fix |
| --- | --- | --- |
| A: holds granted / errors | 10 / 3 server errors | 10 / 0 (40 sold out) |
| B: bookings / errors | 40 / 10 server errors | 50 / 0, event exactly full |
| Hold, median / worst | 26 s / 49 s | 11 s / 23 s |
| Confirm, median / worst | 54 s / 60 s | 22 s / 34 s |
| 100 reads, median / worst | 12 s / 123 s | 4 s / 7 s |

- Correctness held in both runs: no oversell, and after the first run the database showed 40 bookings from 40 distinct holds (80 seats) plus 9 expired holds (18 seats) on the 100-seat event.
- Cause of the errors: the connection pool was 5 (`HikariPool-1 - Connection is not available, request timed out after 30000ms (total=5, active=5)`), so requests waiting more than 30 s failed with 500. Cause of the slowness: Render runs in Oregon and the database was in Singapore, so every query crossed the Pacific while the event lock was held.
- Fix, no cost: in the Aiven console the database moved from Singapore to North America (DigitalOcean New York; on the Developer tier you choose the area, Aiven chooses the city), same plan and price from trial credits; production health answered on every check during the move, and the data came across intact. Then `DB_POOL_SIZE` went from 5 to 15 on staging and production (the server allows 46 connections in total). Production smoke after both: 24/24.
- Still slow under a burst on one event: requests for the same event take turns on the event lock by design, and the free instance has very little CPU (one login alone takes about 3 s). Nothing fails any more.
- This also corrected an earlier statement of mine: I had said a home PC would probably not beat Render, but with the database in Singapore a server in India would have been closer to it than Oregon was.

## Redesign: event programme look (2 Dec 2026)

I pasted a full redesign brief with two reference images (midnight navy shell, printed event posters, an ivory ticket, a hold that becomes a BOOKED stamp). What was built, on `gates/hardening`:

- Brand: a marigold ticket-notch mark (also the favicon), Barlow Condensed for display and DM Sans for text, both self-hosted from npm so nothing loads from another domain. Colours from the brief: midnight #0A1020, navy #131D32 and #1B2941, ivory #FFF5E4, marigold actions with dark text, coral, cyan and cobalt for artwork, mint for success.
- Posters: one SVG component draws each event's poster in the browser (no image requests). The brief said to use the real category when the model has one and never to guess, and the model had none, so V9 adds an optional `category` chosen by the organiser (workshop, coding workshop, concert, talk or meetup, film screening). Events without one get one of three abstract prints in four colour schemes, picked from the event id, so the same event looks the same on its card, page, held ticket and booking. My bookings now also returns each event's category, date and place (`events`, keyed by id, filtered to the user's own rows like the lists).
- Screens: split sign-in with three overlapping prints and "Take your seat." (a short banner on phones); Explore events with a three-card grid, real seat counts, a phone-friendly date filter, and distinct empty, no-match and failed states; the event page with a booking panel that becomes the ticket, a countdown from the server's expiry time, a 230 ms BOOKED stamp (none with reduced motion), and race messages such as "Only 1 seat is available now"; My bookings as tickets plus a quiet history; Create event with a kind-of-event field and a live poster preview.
- Verified locally (backend 67/67 including the new `EventCategoryIT`, lint, build) and in the browser at 1440, 768 and 360 px: sign in, browse, hold 2, refresh keeps the original deadline, confirm turns the ticket to BOOKED, a repeated confirm with the same key returns the same booking (`Idempotent-Replayed: true`, one booking), cancel returns the seats, a hold left alone expires and its seat returns, a second account taking the last seat leaves the first with a clear "Sold out" message, and an organiser creates and opens a categorised event. No horizontal scrolling at 360 px.

## Production release: event programme redesign and React Router 7 (3 Dec 2026)

- Staging (`7de56da`): smoke 29/29. A CONCERT event was stored and returned with its category, an unknown category was refused with 400, and My bookings carried the event's details for the holder only. In the browser as the staging smoke attendee: hold, refresh kept the deadline (01:48), confirm showed the BOOKED stamp (SK-000117), and cancel from My bookings put the seat back.
- I approved promotion, but CI run #81 for `7de56da` was red: the dependency audit found a new high-severity advisory in `react-router` 6.30.6 (open redirect through crafted paths in `Link` and `useNavigate`; the other advisories cover server rendering, which the app does not use). Production already ran that version. No patched 6.x exists, so I chose to upgrade first rather than promote on a red build.
- `0574074` moves `react-router-dom` to 7.18.7 with no code changes (the app uses only `BrowserRouter`, `Routes`, `Link`, `Navigate` and the hooks). Audit clean, lint and build pass. Locally checked: search parameters, card links, hold, confirm, the My bookings link, cancel, the not-found page, log out and the signed-out redirect. CI #82 passed; staging smoke 29/29.
- `main` fast-forwarded from `c51778b` to `0574074`. Production serves the same bundle as staging, My bookings returns the new `events` map (so V9 ran through the migrator user), the sign-in page shows the new design with no console errors, and the production smoke test passed 24/24.
- Not checked on production: an organiser creating a categorised event (the production smoke uses no organiser account) and the signed-in pages in a browser. Existing production events have no category, so they show the abstract prints.

## Downloadable tickets (3 Dec 2026)

I asked for a "Download ticket" option: a printable PDF per booking with the event, attendee, ticket ID, date, start and end time, venue, ticket type, number of tickets, booking date, payment status and a QR code or entry code, built from stored data, downloadable only by the booking's owner, with a success message and clear errors.

Decisions where the data did not exist, taken instead of printing made-up values:
- End time: events had none, so V10 adds an optional `events.ends_at`, set on Create event (after the start, and only with a start). Tickets without one say "end time not announced".
- Ticket type and payment: SeatKeeper has one admission type and no payments, so tickets say "General admission" and "No payment required".
- Entry code: V10 adds `bookings.ticket_code`, a random 12-character code (no 0/O or 1/I) written on the first download, so confirmation and its idempotency are untouched. The QR encodes `SEATKEEPER:<ref>:<code>`. `GET /api/organiser/tickets/{code}` lets the event's organiser check a code at the door and see whether the booking is still confirmed; there is no organiser screen for it yet.

How it works: `GET /api/bookings/{id}/ticket?tz=` (attendees, own confirmed bookings only) draws a one-page A4 PDF on the server with PDFBox 3.0.8 and a vector QR from ZXing 3.5.4; times use the browser's time zone. Another user's booking is 404, an organiser 403, signed out 401, a cancelled booking 409 `BOOKING_CANCELLED`. The built-in PDF fonts cover Western European text only; other characters print as "?" rather than failing. The button sits on upcoming bookings in My bookings and on the confirmed panel of the event page.

Checks: backend 72/72, including `TicketDownloadIT` (reads the details back out of the PDF and decodes the QR from a rendered page); lint and build. Locally: booked 2 seats, downloaded, checked the rendered ticket, saw the success message, and saw the cancelled-booking error after cancelling behind the page; end-time validation at phone width. While testing, a long run of "x" in one of my test event names matched another test's search; the test was changed and the 4 leftover rows in the local test database renamed. CI #94 passed. Staging: smoke 29/29; ticket content correct in IST; other attendee 404, organiser 403, signed out 401; organiser code check (typed in lower case without dashes) showed CONFIRMED, then CANCELLED after a cancel, when the download returned 409; the button in a browser gave "Ticket SK-000123 downloaded as SeatKeeper-ticket-SK-000123.pdf".

Production: I approved promotion; `main` fast-forwarded from `aa950e5` to `01864d1`. The new backend was live after about 100 seconds (V10 ran), the site serves the same bundle as staging, smoke 24/24, and a booking on TechFest 2026 downloaded a correct ticket (other attendee 404, 409 after cancelling; seats back to 186). Not checked on production: the button in a browser and the organiser code check. Not checked anywhere: scanning the QR with a phone camera.

## Booking closes at the start; Check tickets screen (3 Dec 2026)

I asked for an organiser screen to check ticket codes, and for booking to close before an event starts.

- Cut-off, on the server (`bfc5fc5`): under the event lock and by database time, a hold is refused with 409 `BOOKING_CLOSED` once `starts_at` has passed. A hold made less than two minutes before the start expires at the start, so its countdown is honest. A confirm after the start is refused (defence in depth for holds made by the previous release), while an idempotent replay of a confirmation made in time still returns the booking. Undated events stay open. No migration.
- Interface: event cards show "Booking closed"; the event page shows a disabled "Booking closed" button and points to My bookings; near the start the hint and the hold ticket say booking closes at the start; a hold cut short by the start says so and does not offer "Hold seats again".
- Check tickets (`/organiser/check`, organisers only, in the menu): type the entry code (capitals and dashes optional) or paste the QR text. It shows "Valid: admit N" with attendee, seats, ticket ID, event and start; "Not valid: booking cancelled"; or "Not recognised" (including codes for other organisers' events). Recent checks are listed until the page is left. Not built: camera scanning (the browser API it needs is missing in desktop Chrome on Windows, so it could not be tested here) and marking a ticket as used.

Checks: backend 76/76 including `BookingCutoffIT` (started event refused, hold capped at the start, confirm after the start refused, earlier confirmation replays, undated events open); lint and build. Locally: an 80-second hold on an event about to start, released at the start with the booking-closed message; "Booking closed" on the card and page; valid, cancelled, unknown and malformed codes; phone width. CI #98 passed. Staging: smoke 29/29; hold refused on a started event; a hold one minute before the start lasted 58 s; Check tickets showed "Valid: admit 2" for a real code.

Production: I approved promotion and `main` moved from `a2df615` to `bfc5fc5`. Render reported the auto-deploy live at 2:07 PM, but holds on TechFest 2026 (started 2 Dec) were still accepted. The build log showed why: the new instance started Java and never bound its port (Render's port scan timed out at 2:20 PM), while a replacement instance on the previous image came up at 2:06 PM and made the deploy look live. A manual "Deploy latest commit" of the same commit started cleanly; after it, TechFest holds return `BOOKING_CLOSED` and the production smoke passed 24/24. Lesson: after a deploy, check behaviour that only the new version has, not the dashboard status. While waiting, my check loop made about 20 one-seat holds on TechFest as the production smoke attendee (holds 51 to 72); each was cancelled or expired, none became a booking, and TechFest is back to 186 free seats. The local smoke script now skips events that have started, since booking on them is refused.

## Check-in, event editing, notifications, organiser contact (3 Dec 2026)

I asked for: tickets marked as used when checked; an edit option for organisers; a notification icon so attendees hear about changes to events they booked; an organiser contact for questions; booking closed on Intro to Spring Boot workshop; and Code Race 2k26 dated 5 to 8 December 2026 instead of "Date to be announced".

Built (`aebd23c`, migration V11):
- Check-in: Check tickets now admits a ticket in one step (`POST /api/organiser/tickets/{code}/check-in`): ADMITTED marks it used, a second check says ALREADY_USED with the time (an atomic conditional update, so two door staff cannot both admit it), and a cancelled booking is never admitted. A used booking cannot be cancelled (409 `BOOKING_USED`). The organiser's attendee list and CSV gain a check-in column; My bookings shows "Checked in at the entrance".
- Editing: an Edit button per event in My events opens the form filled in. Everything but capacity can change (capacity stays fixed so seats already sold always fit), validated like create. Organisers can also close and reopen booking by hand; holds and confirms then return `BOOKING_CLOSED` with `reason: ORGANISER`.
- Notifications: an edit that changes the name, time, venue, online setting, description or contact writes one notification per attendee with a confirmed booking, in the same transaction. Attendees see a bell with the unread count; opening it lists each change in their own time zone and marks them read. A change to the poster category alone notifies nobody.
- Contact: optional contact email and phone per event, shown on the event page (mail and phone links) and printed on the ticket.

Checks: backend 80/80 including `EventEditIT` (one existing test updated for the new CSV column); lint and build. Locally in the browser: edit with notified count, close and reopen, admit then "Already used", the attendee's bell, contact block and check-in line; at phone width the bell panel overflowed the screen and was fixed, and the edit preview showed capacity instead of seats left and was fixed. CI #102 passed. Staging: smoke 29/29; edit notified exactly the booked attendee with the changed fields; a hold during a manual close was refused; the ticket carried the contact line; check-in gave ADMITTED then ALREADY_USED, and cancelling the used booking was refused (that staging booking stays confirmed and checked in). My first staging script mixed up variables (PowerShell names ignore case) and a passing network error stopped a download, which created and then cancelled three test bookings or holds before the clean run.

Production: I approved promotion; `main` moved from `15f934c` to `aebd23c`. This time I confirmed the new code was answering (the notifications endpoint returned 200) rather than trusting the dashboard. Smoke 24/24; the site serves the same bundle as staging. The event edits needed the organiser account. I did not type the organiser password the owner offered in chat, because I do not enter passwords on live sites; the owner made the changes. Checked through the API afterwards: Intro to Spring Boot workshop has booking closed (a test hold returned `BOOKING_CLOSED`, reason ORGANISER), and Code Race 2k26 runs from 5 Dec 2026 9:00 AM to 8 Dec 2026 6:00 PM IST. The owner's attendee booking on Code Race should have received a notification about the new dates; I could not see that account. The organiser password was shared in chat and should be changed.

## Upcoming, ongoing and completed events (3 Dec 2026)

I asked for events to be grouped as Upcoming, Ongoing and Completed from their real dates and times, updating on their own; for the organiser dashboard and the attendee side to show the three groups; for ongoing and completed events to be viewable without a booking option; and for booking to be allowed only for upcoming events, enforced on the server, with past tickets still available.

Built (`1c5e671`, no migration):
- `EventPhase` works out the phase on every request from `starts_at` and `ends_at` by database time (`UTC_TIMESTAMP(6)`, the same clock as the booking cut-off): UPCOMING before the start or with no date yet, ONGOING until the end, COMPLETED after it. Nothing is stored, so events change group on their own. One rule had to be chosen: an event with a start but no end time is ongoing until the end of its start day in `APP_TIMEZONE` (default Asia/Kolkata), then completed.
- `/api/events` takes `phase` and returns `phaseCounts`; every event view and My bookings' event details carry `phase`.
- Explore events has Upcoming (default), Ongoing and Completed tabs with counts, kept in the address. Ongoing and completed cards and pages show details with "Happening now: booking closed" or "Event ended" and no booking form. The organiser dashboard is grouped into the three phases, with Close and Reopen booking only on upcoming events. My bookings shows Upcoming bookings, Happening now, Completed events (tickets still downloadable), then History.
- Booking restrictions needed no new server rule: holds and confirmations were already refused from the start time on (`BOOKING_CLOSED`, earlier today), which covers ongoing and completed events and direct API calls.

Checks: backend 82/82 including `EventPhaseIT` (each kind of event lands in the right phase; filter, order and counts; holds refused on ongoing and completed events; one event moving through all three phases within seconds, with its booking listed and its ticket downloading afterwards); lint and build. Locally in the browser: the three tabs and their wording, an ended event's page without booking, its booking under Completed events with the ticket still served, and the grouped organiser dashboard (to get an ended event with a booking, I booked one as the test attendee and moved its dates back in the local database). At phone width the tabs needed sideways scrolling and were changed to share the width; the event page label ran the category and phase together and gained a space. CI #106 passed. Staging: smoke 29/29, phases and counts correct, a hold on an ongoing event refused (staging had no completed events to look at).

Production: I approved promotion; `main` moved from `38e4ea5` to `1c5e671`. The new code was answering about a minute after the push (the event list returned `phaseCounts`). Smoke 24/24; the site serves the same bundle as staging; a hold on TechFest 2026 was refused. Production then had Intro to Spring Boot workshop (1 to 2 Dec, booking also closed by hand) and TechFest 2026 as Completed, and Code Race 2k26 and Guest Talk as Upcoming. Nothing was ongoing on production, so that group was only seen locally and on staging.

## Camera scanning and tickets in other scripts (3 Dec 2026)

I asked to fix two known gaps: Check tickets had no camera scanning, and PDF tickets printed characters outside Western European languages (such as Devanagari) as "?".

Built (`029f3a0`, no migration):
- Scanning: Check tickets reads the ticket's QR code with the device camera. Frames are decoded in the browser with jsQR (loaded only when scanning starts), so it does not need the browser barcode API that desktop Chrome on Windows lacks. After each ticket it pauses until "Scan next ticket", so the result stays up and the same ticket is not read twice. Typing the code still works.
- Ticket text: what the built-in PDF fonts cannot show is shaped with bundled Noto fonts (3 MB, Open Font License) and drawn as outlines, so letters join and reorder correctly. Covered: the main Indian scripts, Arabic and Urdu, Greek, Cyrillic, accented Latin and emoji. Fonts load on demand, and a ticket still renders if they cannot. Limits: Chinese, Japanese, Korean and other scripts still print as "?", and outlined text cannot be selected in the PDF.

Checks: backend 86/86 including `TicketTextTest`; lint and build; rendered tickets in each script looked at by eye. Scanning was tested with a simulated camera showing QR codes from real ticket PDFs: admitted, next ticket, already used, unrelated QR code, blocked camera, camera off after leaving the page, phone layout. CI #110 passed. Staging: smoke 29/29, a Hindi, Kannada and Tamil ticket correct, scanning works under the live security headers. Not tested: a physical camera.

Two false alarms, both from this computer's network: the first push failed while git's last line said "Everything up-to-date" (now checked against the remote), and staging downloads seemed to take 45 s, of which about 42 s was connecting and 1 to 5 s the server.

Production: I approved promotion; `main` moved from `8a29a75` to `029f3a0`. The smoke test now signs up its attendee with a Hindi name and downloads a ticket, which only the new version prints correctly: 25/25, under 4 s for that ticket.

## Launch status

Live at https://seatkeeper.orbitqo.in with the hard-gate release and the redesigned UI. Verified email signup is live in production (Resend, `otp-notify.orbitqo.in`). Password reset by email, the owner details, the least-privilege production database users and the admin password rotation are done. Still pending, both for the owner: making the repository public at the deadline, and the submission form (due by the end of Friday 4 December 2026).
