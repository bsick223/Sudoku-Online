-- =====================================================================================
-- Sudoku Online: verify the database after setup or after moving it to a new machine.
--   mysql -u sudoku -p sudoku_online < database/verify.sql
-- Every check should report OK. Tables are created automatically the first time the server
-- starts; to create them before that, run:  mysql -u sudoku -p sudoku_online < src/main/resources/schema.sql
-- =====================================================================================

SELECT CASE WHEN COUNT(*) = 7 THEN 'OK' ELSE CONCAT('FAIL: found ', COUNT(*), ' of 7 tables') END
           AS tables_present
  FROM information_schema.tables
 WHERE table_schema = DATABASE()
   AND table_name IN ('users', 'guests', 'matches', 'user_achievements', 'matchmaking_queue',
                      'password_reset_tokens', 'app_settings');

SELECT CASE WHEN COUNT(*) = 3 THEN 'OK' ELSE 'FAIL: rating columns missing' END AS rating_columns
  FROM information_schema.columns
 WHERE table_schema = DATABASE() AND table_name = 'users'
   AND column_name IN ('rating_easy', 'rating_medium', 'rating_hard');

SELECT CASE WHEN COUNT(*) >= 2 THEN 'OK' ELSE 'FAIL: unique username/email keys missing' END AS unique_keys
  FROM information_schema.table_constraints
 WHERE table_schema = DATABASE() AND table_name = 'users' AND constraint_type = 'UNIQUE';

SELECT CASE WHEN COUNT(*) = 0 THEN 'OK' ELSE CONCAT('FAIL: ', COUNT(*), ' password(s) not hashed') END
           AS passwords_hashed
  FROM users
 WHERE password_hash NOT LIKE '{pbkdf2@%';

SELECT CASE WHEN COUNT(*) = 0 THEN 'OK' ELSE CONCAT('FAIL: ', COUNT(*), ' rating(s) out of range') END
           AS ratings_in_range
  FROM users
 WHERE rating_easy NOT BETWEEN 0 AND 4000
    OR rating_medium NOT BETWEEN 0 AND 4000
    OR rating_hard NOT BETWEEN 0 AND 4000;

SELECT CASE WHEN COUNT(*) = 0 THEN 'OK' ELSE CONCAT('FAIL: ', COUNT(*), ' match board(s) malformed') END
           AS boards_well_formed
  FROM matches
 WHERE CHAR_LENGTH(starting_board) <> 81 OR CHAR_LENGTH(solution_board) <> 81;

-- Summary of stored data (informational).
SELECT (SELECT COUNT(*) FROM users)                                       AS registered_players,
       (SELECT COUNT(*) FROM matches WHERE game_mode <> 'practice'
                                       AND status IN ('completed', 'abandoned')) AS finished_matches,
       (SELECT COUNT(*) FROM matches WHERE game_mode = 'practice')         AS practice_puzzles_solved,
       (SELECT COUNT(*) FROM user_achievements)                           AS achievements_earned;
