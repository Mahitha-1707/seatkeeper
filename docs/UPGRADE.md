# SeatKeeper upgrade: status, gap analysis and plan

Branch: `upgrade/phase-1-ui`. Nothing on this branch is deployed. Production (`main`, https://seatkeeper.orbitqo.in) is unchanged.

## 1. Baseline (29 Nov 2026, before any change)

| Check | Command | Result |
| --- | --- | --- |
| Backend tests (real MySQL 9.6, `seatbook_test`) | `cd backend; $env:DB_PASSWORD="..."; .\mvnw.cmd test` | 15 run, 0 failures, 0 errors, BUILD SUCCESS (1:57) |
| Frontend build | `cd frontend; npm run build` | built |
| Live domain | `curl https://seatkeeper.orbitqo.in/`, `/api/health`, `/api/events` (no token) | 200, 200 `{"status":"ok"}`, 401 |

## 2. Flow trace (UI to database), as it works today

| Flow | UI | API | Database |
| --- | --- | --- | --- |
| Signup | SignupPage | `POST /api/auth/signup` | `users` insert with role `USER` fixed in SQL; bcrypt hash; `auth_tokens` row (SHA-256 of token) |
| Login | LoginPage | `POST /api/auth/login` | bcrypt check (dummy hash when unknown email); new `auth_tokens` row |
| Every request | `api.js` adds `Authorization: Bearer` | `TokenAuthenticationFilter` | joins `auth_tokens` to `users` each request; role read from DB |
| Create event | Organiser dashboard | `POST /api/events` (ROLE_ORGANISER) | `events` insert; capacity never updated |
| Availability | Events, Event page (polling) | `GET /api/events`, `/api/events/{id}` | one statement: capacity minus unexpired HELD minus CONFIRMED, cutoff `UTC_TIMESTAMP(6)` |
| Hold | Event page | `POST /api/events/{id}/holds` | READ COMMITTED tx; `SELECT ... FOR UPDATE` on event; DB time; conditional `INSERT ... SELECT ... WHERE capacity - held - booked >= n` |
| Confirm | HoldPanel (`Idempotency-Key` per hold in sessionStorage, retried on timeout) | `POST /api/holds/{id}/confirm` | ownership, stored-result replay, event lock, re-read, deadline check, hold to CONFIRMED, booking insert (`UNIQUE hold_id`), `confirmations` insert (`UNIQUE user_id, key`) |
| Cancel | HoldPanel, My bookings dialog | `POST /api/holds/{id}/cancel`, `/api/bookings/{id}/cancel` | event lock, guarded UPDATE; repeat releases 0 |
| Expiry | countdown from server `expiresAt` | none | lazy: `expires_at > db_now` predicate everywhere; no worker |

## 3. Phase 1 (this branch): done and verified

Changes:
- `frontend/src/styles.css` rewritten as a design system: page `#F6F8FA`, surface `#FFFFFF`, navy `#14263D`, primary `#0F5F5B` / hover `#0A4B48`, text `#172635`, muted `#526275`, separators `#DCE3E9`, control borders `#6B7886`; 4/8/12/16/24/32/48 spacing; 8 px control and 12 px card radii; 44 px controls; one shadow; solid primary, outline secondary, red destructive.
- Shared `AuthLayout` (quiet header, 440 px card, footer Privacy/Terms/Support) for Log in, Sign up and Reset password. Show/hide password, persistent labels, correct `autocomplete`, inline validation, submitting states, values kept on error. All error text comes from `src/errors.js`; raw server messages are never shown.
- New pages: Event details (`/events/:id`) with quantity picker and the 2-minute explanation next to the Hold button; Organiser dashboard (`/organiser`) with real held/booked/available per event and the create form; Support; Reset password (honest "not available yet" until Phase 2).
- Events list order: name, date, venue or online, availability, action. Plain labels: "Sold out", "Hold expires in 01:42", "Booking confirmed". Booking reference `SK-000042` (derived from the booking id).
- Loading skeletons, empty states, error states with Try again. Polling every 5 to 10 s plus refresh on tab focus.
- Native `<dialog>` for cancel confirmation (focus trapped, Escape closes, focus returns). Status badges always include text. Timer announces only at 60/30/10 s, never every second.
- Per-page titles, favicon in navy/teal, `apple-touch-icon.png`, Open Graph and Twitter metadata, `og-image.png` (1200x630).
- Legal and support pages read operator facts from one file, `frontend/src/siteConfig.js`; missing facts render as "[...: not yet provided]".
- Backend: Flyway `V2__event_details.sql` adds nullable `starts_at`, `venue`, `description` and `is_online DEFAULT FALSE` (additive; the current production version runs unchanged against it). `GET /api/organiser/events` (ROLE_ORGANISER, own events only). Event and My Bookings responses include the new fields.

Behaviour changes for existing users: event booking moved from the list to the event page; "Create event" moved to `/organiser` (`/events/new` redirects); events are ordered by date, undated events last.

Verification:

| Check | Result |
| --- | --- |
| Backend tests | 17 run, 0 failures (15 existing + 2 new in `EventDetailsIT`), twice |
| Upgrade of existing data | Flyway applied V2 to `seatbook_test` (with prior test data) and to the local `seatkeeper` database (real events, users, bookings); existing workshop still showed 28 of 30 |
| Contrast (computed) | text 15.4:1 / 14.5:1, muted 6.2:1 / 5.9:1, white on primary 7.5:1, control border 4.5:1, danger 6.6:1 |
| Browser, local (backend 8081, Vite 5174) | login validation, wrong password message with email kept, show/hide, login, events, event page, hold 2 (10 to 8), countdown, confirm (SK-000002 shown only after 201), My bookings, cancel dialog (Escape keeps booking, focus returns), cancel (2 released), organiser breakdown |
| Widths | no horizontal scroll on any page at 360, 720 (1440 at 200% zoom) and 768 px; 1440 checked |
| Keyboard | skip link visible on focus; login order email, password, Show, Forgot password, Log in (fixed during testing) |
| Design rules scan | no em/en dashes, emoji, purple, pill radii, blur, gradients, "Made with AI", or inline styles |

Not yet verified: a real screen reader (NVDA/VoiceOver) pass; actual browser zoom to 200% (approximated with a 720 px viewport); Vercel preview of this branch (see 6).

## 4. Gaps against the brief, by phase

### Phase 2: email OTP, recovery, cookie sessions
Not started. Needs decisions and access that only the owner has:

| Item | Blocker |
| --- | --- |
| Transactional email provider (e.g. Resend, Postmark, Amazon SES, Brevo) | Owner picks one and creates an API key (stored only in Render) |
| Sender on `orbitqo.in` with SPF, DKIM, DMARC | GoDaddy DNS changes by the owner. The domain already has one SPF TXT record for Zoho; the provider must be merged into that same record (two SPF records break both) |
| Staging with its own DB and mail | A second Render service and database; Aiven free-plan limits to be checked |
| Cookie sessions (Secure, HttpOnly, SameSite, CSRF, rotation) | Replaces bearer tokens; needs a check that Vercel rewrites pass `Set-Cookie` through, and a CSRF token flow in `api.js`; every integration test's client changes |
| Existing accounts | Proposed: add `email_verified_at` (NULL for existing users), let them log in, prompt to verify, require verification before booking after a grace date |

### Phase 3: booking under load
Already in place: event-row lock for every inventory mutation, conditional insert, DB UTC time after lock, lazy expiry with one rule (`expires_at > now`, so a hold is dead at exactly `expires_at`), idempotent confirm with `UNIQUE (user_id, key)` and `UNIQUE hold_id`, guarded cancels, two-instance test.
Gaps:
- Request fingerprint on confirmations (V3: `request_hash` column; reject same key with different payload). Today the only payload is the hold id, already checked.
- Limit on active holds per user per event (policy to choose, e.g. one active hold).
- Fairness statement: InnoDB lock waits are not a FIFO guarantee; the policy is "first transaction to commit wins". A durable FIFO queue is not required by the challenge and is not planned unless the owner asks.
- Tests to add: 100 requests vs 10 seats, confirm vs expiry at the boundary, app restart during an active hold, retry wrapper for deadlocks/lock timeouts.
- Optional sweeper that marks expired holds for reporting (correctness does not depend on it).

### Phase 4: features
Not started: search, date filters, pagination; drafts, publish, cancel event; capacity edits (must lock the event row and refuse below held + booked); attendee search and CSV export (requires a Privacy Policy update, since organisers would then see attendee names and emails); notification outbox with async delivery (depends on Phase 2 email); profile and password change; waitlist, calendar export, QR check-in.

### Phase 5: operations
Not started: GitHub Actions CI (frontend build, backend tests against a MySQL service container, dependency and secret scanning); request IDs and structured redacted logs; separate least-privilege runtime DB user with a migration-only Flyway user; backups and a tested restore (Aiven free-plan backup support to be confirmed); alerts (needs a monitoring service); staging promotion step; runbook.

## 5. Recommended order before the 5 Dec 2026 deadline

1. Deploy Phase 1 (this branch) after the owner reviews it. V2 is additive, so the risk is low.
2. Phase 3 hardening and tests (no external dependencies).
3. CI pipeline, request IDs and structured logs (no external dependencies).
4. Phase 2 only once the email provider and DNS are ready. It rewrites authentication, so it should not land in the last 48 hours before submission.
5. Phase 4 items in priority order after that.

## 6. How to review Phase 1 locally

```powershell
cd C:\Users\admin\OneDrive\Desktop\snovasys\backend; $env:DB_PASSWORD = "..."; $env:DB_URL = "jdbc:mysql://localhost:3306/seatkeeper?connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true&allowPublicKeyRetrieval=true"; .\mvnw.cmd spring-boot:run
```
```powershell
cd C:\Users\admin\OneDrive\Desktop\snovasys\frontend; npm run dev
```
Open http://localhost:5173. A Vercel preview of this branch would call the production API, which does not have V2 or `/api/organiser/events` yet, so review locally until the backend is deployed.

## 7. Production rollout for Phase 1

1. Back up the Aiven database (or confirm Aiven's automatic backup exists).
2. Merge `upgrade/phase-1-ui` into `main` and push. Render rebuilds; Flyway applies V2 on startup (log: `Successfully applied 1 migration ... now at version v2`).
3. Vercel rebuilds the frontend from `main`.
4. Smoke test on https://seatkeeper.orbitqo.in: login, events, event page, hold, confirm, My bookings, organiser dashboard.
5. Rollback: revert the merge commit and push. V2 columns can stay; the previous version ignores them.
