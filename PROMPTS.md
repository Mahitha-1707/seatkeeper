# PROMPTS.md

A log of the prompts used to build this project with an AI coding assistant (Claude Code), where its output was wrong or incomplete, how that was corrected, and how the correction was verified. Entries are added as the work happens. Nothing here is reconstructed after the fact.

## Prompts used

### Prompt 1 (27 Nov 2026)
The full hackathon brief, pasted as given: build an event seat-booking app (React + Vite, Spring Boot + Spring Security + Spring JDBC, MySQL 8 + Flyway, Maven, JUnit against real MySQL), with the required user flows, database guarantees G1 to G5, the MySQL test list, design rules, launch requirements and deliverables. It also asked for the code to be delivered in three sections (MySQL Workbench, Spring Tools for Eclipse, VS Code), with paths, complete files, setup steps, run commands and an end-to-end check. The user added: "also give with commands to run".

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

Verified by passing tests (runs 3 and 4): G1 last-seat race and mixed-quantity concurrency across two backend instances; G2 lazy expiry releasing seats with no user action and blocking late confirmation; G3 concurrent same-key replay, replay after TTL and after cancellation, key reuse rejected, different keys giving one booking; G4 401 without a token, 403 for non-organiser event creation, 404 for other users' IDs, My Bookings isolation; G5 API availability matching an independent SQL recomputation, confirm-vs-cancel races and repeated cancellations releasing seats once.

## Launch status

Not deployed. No hosting account, custom domain or submission-form access has been provided in this session.
