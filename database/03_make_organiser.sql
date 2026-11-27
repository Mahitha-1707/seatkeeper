-- Promote an existing account to organiser for the demo.
-- 1. Sign up in the app with the email you want to use.
-- 2. Replace the email below and run this in MySQL Workbench.
-- 3. Log out and log in again in the app (the role is read from the database
--    on every request, so the next request already sees it).

USE seatbook;

UPDATE users SET role = 'ORGANISER' WHERE email = 'organiser@example.com';

SELECT id, email, role FROM users WHERE email = 'organiser@example.com';
