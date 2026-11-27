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
| 3 | The integration test classes were named `*IT.java`, but the Maven Surefire defaults only pick up `*Test`/`*Tests`/`*TestCase`, so `mvn test` would have silently skipped them. | Added explicit `<includes>` for `**/*IT.java` in `pom.xml`. | Pending the first MySQL test run (see below). |

## Manual checks

- 27 Nov 2026, local (MySQL 9.6, Spring Boot from STS on 8080, Vite on 5173), done by the user and reported in chat: signed up an account, promoted it with `UPDATE users SET role = 'ORGANISER'`, created a 30-seat workshop, signed up a second user, held 2 seats, confirmed them. MySQL Workbench showed capacity 30, on_hold 0, booked 2, and one CONFIRMED 2-seat booking for the second user, matching the UI. The local app database is named `seatkeeper` (set through `DB_URL`) because an existing `seatbook` schema on this machine already contained tables.

## Test runs

No MySQL integration test run yet. The local `seatbook_test` database and `seatbook_app` user must be created first (README section 1). Results will be recorded here exactly as Maven prints them.

## Launch status

Not deployed. No hosting account, custom domain or submission-form access has been provided in this session.
