-- =====================================================================================
-- Sudoku Online: create the database and the application's MySQL account.
--
-- Easiest: run scripts/setup-database.ps1 (Windows) or scripts/setup-database.sh (macOS/Linux),
-- which substitute the password from the SUDOKU_DB_PASSWORD environment variable.
--
-- Manually: replace __SUDOKU_DB_PASSWORD__ below (both places) with a password of your choice,
-- then run as the MySQL root user:   mysql -u root -p < database/create-database.sql
-- Use the same password for SUDOKU_DB_PASSWORD when starting the server.
-- =====================================================================================

CREATE DATABASE IF NOT EXISTS sudoku_online
    CHARACTER SET utf8mb4
    COLLATE utf8mb4_0900_ai_ci;

-- The server connects from the same machine; both host forms cover "localhost" and "127.0.0.1".
CREATE USER IF NOT EXISTS 'sudoku'@'localhost' IDENTIFIED BY '__SUDOKU_DB_PASSWORD__';
CREATE USER IF NOT EXISTS 'sudoku'@'127.0.0.1' IDENTIFIED BY '__SUDOKU_DB_PASSWORD__';

-- Least privilege: the game can read and write its own tables and create them at first start.
GRANT SELECT, INSERT, UPDATE, DELETE, CREATE, ALTER, INDEX, REFERENCES
    ON sudoku_online.* TO 'sudoku'@'localhost';
GRANT SELECT, INSERT, UPDATE, DELETE, CREATE, ALTER, INDEX, REFERENCES
    ON sudoku_online.* TO 'sudoku'@'127.0.0.1';

FLUSH PRIVILEGES;

SELECT 'Database sudoku_online and user sudoku are ready.' AS status;
