# PROMPTS.md

A log of the prompts used to build this project with an AI coding assistant (Claude Code), where its output was wrong or incomplete, how that was corrected, and how the correction was verified. Entries are added as the work happens. Nothing here is reconstructed after the fact.

## Prompts used

### Prompt 1 (27 Nov 2026)
The full hackathon brief, pasted as given: build an event seat-booking app (React + Vite, Spring Boot + Spring Security + Spring JDBC, MySQL 8 + Flyway, Maven, JUnit against real MySQL), with the required user flows, database guarantees G1 to G5, the MySQL test list, design rules, launch requirements and deliverables. It also asked for the code to be delivered in three sections (MySQL Workbench, Spring Tools for Eclipse, VS Code), with paths, complete files, setup steps, run commands and an end-to-end check. The user added: "also give with commands to run".

### Prompt 2 (28 Nov 2026)
"i want to change frontend to something like realistic ui with glassmorphism and claymorphism effects", followed mid-task by a restatement of the design rules: no purple gradients, pill-shaped buttons, fake reviews, fake metrics, vague hero text, emoji icons, em dashes, over-the-top scroll animation, AI-slop photos or copy, cursor animation or fake customer counters; no launch before a custom domain, favicon, no "Made with AI" tag, Privacy Policy and Terms pages; "make no mistakes".

Result: `frontend/src/styles.css` rewritten. Glass (translucent white, `backdrop-filter` blur) for header, footer, cards, tables and legal pages; clay (soft raised and pressed shadows) for buttons, inputs, the countdown and the hold panel. Blue, teal and sand background tones only. Corner radii 6 to 18 px, never pill-shaped. Solid fallbacks for browsers without `backdrop-filter` and for `prefers-reduced-transparency`. Motion limited to a 1 px button lift, disabled under `prefers-reduced-motion`. Added a seat meter per event using the native `<progress>` element, driven by the real `capacity` and `available` values (an inline `style` width would be blocked by the production Content-Security-Policy).

First version: the background was too pale for the glass blur to be visible in a screenshot. Increased the background colour strength.

Checks done after the change (28 Nov 2026):
- Repo scan: no em or en dashes, no emoji in 52 source files, no purple hues in `styles.css`, no radius that makes a pill, no "Made with AI" text.
- Built-in browser against the local app: signup page, events page with the meter, a live 1-seat hold with countdown, cancel (availability back to 28 of 30), My bookings table.
- 375 px mobile width: no horizontal scroll (`scrollWidth` 375 = `clientWidth` 375); keyboard focus shows a solid amber outline.
- `npm run build` succeeded.
- A test account `ui-check-7f3a@example.test` was created in the local `seatkeeper` database for this check.

### Prompt 3 (28 Nov 2026)
"remove this icon and keep something realistic" (screenshot of the flat blocky chair logo in the header).

Result: `frontend/public/favicon.svg` redrawn as a shaded auditorium seat (backrest, cushion, armrests, legs, floor shadow) on a blue tile; the same file is the favicon and the header logo (header size 24 to 30 px). First redraw had a horizontal and a vertical stitch line on the backrest that together looked like a cross; replaced with two vertical channel-stitch lines. Checked by viewing the SVG full size and the header in the built-in browser.

### Prompt 4 (28 Nov 2026)
"could you keep this in that icon place" with a screenshot of a line-art hand holding a ticket. The screenshot was a watermarked Adobe Stock preview, which is a licensed image and was not copied or traced.

Result: an original SVG drawn from scratch with the same idea, in `frontend/public/favicon.svg` (favicon and header logo): a tilted ticket with side notches, perforation lines and barcode, held by a fist with thumb, finger lines, shirt cuff with button, and sleeve, in white line art on the blue tile. Iterations: v1 ran off the top edge and the hand looked like a bottle; v2 fixed size and redrew the hand; v3 moved the finger lines away from the thumb because together they read as the letter "e". Checked at 256, 32 and 16 px and in the header in the built-in browser.

### Prompt 5 (28 Nov 2026)
"then this? with colour and fit matching to our ui" with an image of the logo of Seated, a real ticketing company (a person in a director's chair above the word "seated"). Not copied or imitated: using another ticketing company's mark on a booking site would be trademark infringement.

Result: an original flat mark in the same simple, geometric style, in `frontend/public/favicon.svg`: a light ticket with side notches on the app's blue tile, with a seat (backrest, cushion, legs) cut out of its centre as negative space. Checked at 256, 32 and 16 px and in the header in the built-in browser.

### Prompt 6 (28 Nov 2026)
The official problem statement pasted in full (flows 1 to 7, G1 to G5, deliverables, deadline Saturday 5 December 2026 12:00 AM).

Review against it: every flow and guarantee was already implemented and tested. One gap in wording: G1 says the guarantee must be a database guarantee, "not an `if` check in application code". The hold path locked the event row with `SELECT ... FOR UPDATE` (an accepted method) but then decided "does it fit?" with a Java `if` inside the lock. Changed `BookingService.createHold` so the insert itself is conditional (`INSERT ... SELECT ... WHERE capacity - held - booked >= :n`); 0 rows inserted means refused. Verified by test run 5 below.

## Where AI output was wrong or incomplete, and the fix

| # | What was wrong | Correction | How it was verified |
| --- | --- | --- | --- |
| 1 | The machine had no `mvn` on PATH, so a normal Maven build could not run. | Built with the Maven 3.9.11 jars bundled in Spring Tools for Eclipse, then generated the official Maven wrapper (`backend/mvnw.cmd`, `maven-wrapper-plugin` 3.3.2) so the repo builds without a Maven install. | `compile` and `test-compile` both ended in `BUILD SUCCESS`. |
| 2 | The first `HoldPanel` version reported a non-retryable confirm failure (for example `HOLD_EXPIRED`) by asking the parent to refresh with no message. The refresh removes the hold from the list, so the error would have vanished with it. | The panel now hands the error text to the parent page, which shows it after the refresh. | Code review only so far. Not yet exercised in a browser. |
| 3 | The integration test classes were named `*IT.java`, but the Maven Surefire defaults only pick up `*Test`/`*Tests`/`*TestCase`, so `mvn test` would have silently skipped them. | Added explicit `<includes>` for `**/*IT.java` in `pom.xml`. | Surefire ran `ConcurrencyIT`, `ExpiryIT` and `SecurityIT` (15 tests) in the runs below. |
| 4 | The two-instance test started its second app with `SpringApplicationBuilder.properties("server.port=0")`. Those are default properties, which `server.port=${PORT:8080}` in `application.properties` overrides, so the second instance tried port 8080 and failed with `PortInUseException` while the STS app was running (user's run 1). | Pass the port as a command-line argument, `.run("--server.port=0")`, which outranks `application.properties`. | Run 2: `ConcurrencyIT` 6/6 passed, including the two-instance test, with the STS app still on 8080. |
| 5 | `ExpiryIT` used a 3-second hold TTL. In run 2 a hold created mid-test expired before the next assertion on a slow moment (`expected: 0L but was: 2L` at `ExpiryIT.java:47`). The booking logic behaved correctly; the test window was too tight. | Test TTL raised to 10 s (`ExpiryIT.TTL_SECONDS`), sleeps are TTL + 1 s. Production TTL is unchanged at 120 s. | Runs 3 and 4: `ExpiryIT` 3/3 passed. |

## Manual checks

- 27 Nov 2026, local (MySQL 9.6, Spring Boot from STS on 8080, Vite on 5173), done by the user and reported in chat: signed up an account, promoted it with `UPDATE users SET role = 'ORGANISER'`, created a 30-seat workshop, signed up a second user, held 2 seats, confirmed them. MySQL Workbench showed capacity 30, on_hold 0, booked 2, and one CONFIRMED 2-seat booking for the second user, matching the UI. The local app database is named `seatkeeper` (set through `DB_URL`) because an existing `seatbook` schema on this machine already contained tables.

## Test runs

All runs: local MySQL 9.6, database `seatbook_test`, command `cd backend; $env:DB_PASSWORD = "..."; .\mvnw.cmd test`.

| Run | Date | Result | Notes |
| --- | --- | --- | --- |
| 1 | 28 Nov 2026 | `Tests run: 15, Failures: 0, Errors: 1` BUILD FAILURE | Error: two-instance test, port 8080 in use (fix #4). The other 14 passed. |
| 2 | 28 Nov 2026 | `Tests run: 15, Failures: 1, Errors: 0` BUILD FAILURE | `ConcurrencyIT` 6/6 passed. `ExpiryIT.expiredHoldReleasesSeatsWithoutAnyUserAction` failed on test timing (fix #5). |
| 3 | 28 Nov 2026 | `Tests run: 15, Failures: 0, Errors: 0, Skipped: 0` BUILD SUCCESS (1:21 min) | ConcurrencyIT 6, ExpiryIT 3, SecurityIT 6. |
| 4 | 28 Nov 2026 | `Tests run: 15, Failures: 0, Errors: 0, Skipped: 0` BUILD SUCCESS (1:59 min) | Repeat of run 3, unchanged code. |
| 5 | 28 Nov 2026 | `Tests run: 15, Failures: 0, Errors: 0, Skipped: 0` BUILD SUCCESS (1:44 min) | After the conditional `INSERT ... SELECT` change to hold creation (Prompt 6). |

Verified by passing tests (runs 3 and 4): G1 last-seat race and mixed-quantity concurrency across two backend instances; G2 lazy expiry releasing seats with no user action and blocking late confirmation; G3 concurrent same-key replay, replay after TTL and after cancellation, key reuse rejected, different keys giving one booking; G4 401 without a token, 403 for non-organiser event creation, 404 for other users' IDs, My Bookings isolation; G5 API availability matching an independent SQL recomputation, confirm-vs-cancel races and repeated cancellations releasing seats once.

## Launch status

Not deployed. No hosting account, custom domain or submission-form access has been provided in this session.
