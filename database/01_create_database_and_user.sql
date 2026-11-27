-- Seatkeeper: one-time local setup. Run this in MySQL Workbench while
-- connected as root (or another admin account).
--
-- Before running: replace CHANGE_ME_APP_PASSWORD with a password of your own.
-- Do not commit the edited file. Put the same password in the DB_PASSWORD
-- environment variable for Spring Boot.
--
-- Flyway creates every application table when Spring Boot starts.
-- This script only creates the empty databases and the application user.

CREATE DATABASE IF NOT EXISTS seatbook
  CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;

-- Separate database used only by the JUnit integration tests.
CREATE DATABASE IF NOT EXISTS seatbook_test
  CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;

CREATE USER IF NOT EXISTS 'seatbook_app'@'localhost'
  IDENTIFIED BY 'CHANGE_ME_APP_PASSWORD';

-- Flyway needs CREATE/ALTER/INDEX/REFERENCES/DROP to apply migrations.
-- The app needs SELECT/INSERT/UPDATE/DELETE. SELECT ... FOR UPDATE needs UPDATE.
GRANT SELECT, INSERT, UPDATE, DELETE, CREATE, ALTER, INDEX, REFERENCES, DROP
  ON seatbook.* TO 'seatbook_app'@'localhost';

GRANT SELECT, INSERT, UPDATE, DELETE, CREATE, ALTER, INDEX, REFERENCES, DROP
  ON seatbook_test.* TO 'seatbook_app'@'localhost';

FLUSH PRIVILEGES;

-- Check: the grants should list both databases.
SHOW GRANTS FOR 'seatbook_app'@'localhost';
