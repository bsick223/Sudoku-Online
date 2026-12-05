-- Sudoku Online database schema (MySQL 8.4; also runs on H2 in MySQL mode for automated tests).
-- Spring Boot runs this script at every startup. Every statement is idempotent (IF NOT EXISTS),
-- so restarting the server never deletes data. All DATETIME values are stored in UTC.

-- Registered players: credentials, per-difficulty Elo ratings, XP and saved preferences.
CREATE TABLE IF NOT EXISTS users (
    user_id         INT           NOT NULL AUTO_INCREMENT,
    username        VARCHAR(30)   NOT NULL,              -- shown on leaderboards; 3-30 letters, digits, underscores
    username_key    VARCHAR(30)   NOT NULL,              -- lower-case copy: usernames are unique ignoring case
    display_name    VARCHAR(40)   NOT NULL,
    email           VARCHAR(254)  NULL,                  -- optional; used for password resets
    email_key       VARCHAR(254)  NULL,
    password_hash   VARCHAR(255)  NOT NULL,              -- salted PBKDF2-HMAC-SHA256, never plaintext
    avatar          VARCHAR(30)   NOT NULL DEFAULT 'fox',
    board_theme     VARCHAR(20)   NOT NULL DEFAULT 'light',
    accent_color    VARCHAR(20)   NOT NULL DEFAULT 'indigo',
    keybind_preset  VARCHAR(20)   NOT NULL DEFAULT 'standard',
    keybinds        VARCHAR(500)  NOT NULL DEFAULT '{}', -- JSON: {"notes":"N","erase":"Backspace",...}
    timer_enabled   BOOLEAN       NOT NULL DEFAULT TRUE,
    rating_easy     INT           NOT NULL DEFAULT 1000,
    rating_medium   INT           NOT NULL DEFAULT 1000,
    rating_hard     INT           NOT NULL DEFAULT 1000,
    xp              INT           NOT NULL DEFAULT 0,
    creation_date   DATETIME      NOT NULL,
    PRIMARY KEY (user_id),
    CONSTRAINT uq_users_username UNIQUE (username_key),
    CONSTRAINT uq_users_email UNIQUE (email_key)
);

-- Guests who chose "play as guest". Their XP and games move to an account if they register.
CREATE TABLE IF NOT EXISTS guests (
    guest_key     CHAR(64)     NOT NULL,                 -- SHA-256 of the token kept in the guest's browser
    guest_name    VARCHAR(30)  NOT NULL,
    xp            INT          NOT NULL DEFAULT 0,
    created_at    DATETIME     NOT NULL,
    last_seen_at  DATETIME     NOT NULL,
    PRIMARY KEY (guest_key)
);

-- Every match (ranked or casual) and every solved practice puzzle (player 2 empty).
CREATE TABLE IF NOT EXISTS matches (
    match_id               INT          NOT NULL AUTO_INCREMENT,
    game_mode              VARCHAR(10)  NOT NULL,        -- ranked, shared (ranked on a shared board), casual, practice
    difficulty             VARCHAR(10)  NOT NULL,        -- easy, medium, hard
    status                 VARCHAR(15)  NOT NULL,        -- waiting, in_progress, completed, abandoned, cancelled
    player1_id             INT          NULL,            -- NULL when player 1 is a guest
    player1_guest_key      CHAR(64)     NULL,
    player1_name           VARCHAR(30)  NOT NULL,        -- name at the time of the match
    player2_id             INT          NULL,
    player2_guest_key      CHAR(64)     NULL,
    player2_name           VARCHAR(30)  NULL,
    starting_board         CHAR(81)     NOT NULL,        -- 0 = empty cell, 1-9 = clue
    solution_board         CHAR(81)     NOT NULL,
    player1_board          CHAR(81)     NULL,            -- final boards
    player2_board          CHAR(81)     NULL,
    winner_id              INT          NULL,            -- registered winner, if any
    winner_slot            TINYINT      NULL,            -- 1 or 2; NULL for a draw or no-contest
    end_reason             VARCHAR(15)  NULL,            -- solved, forfeit, abandoned, time_limit, board_full
    player1_mistakes       INT          NOT NULL DEFAULT 0,
    player2_mistakes       INT          NOT NULL DEFAULT 0,
    player1_rating_before  INT          NULL,            -- ratings are recorded for ranked matches only
    player1_rating_after   INT          NULL,
    player2_rating_before  INT          NULL,
    player2_rating_after   INT          NULL,
    player1_xp             INT          NOT NULL DEFAULT 0,
    player2_xp             INT          NOT NULL DEFAULT 0,
    duration_ms            BIGINT       NULL,
    created_at             DATETIME     NOT NULL,
    started_at             DATETIME     NULL,
    ended_at               DATETIME     NULL,
    PRIMARY KEY (match_id),
    CONSTRAINT fk_matches_player1 FOREIGN KEY (player1_id) REFERENCES users (user_id) ON DELETE SET NULL,
    CONSTRAINT fk_matches_player2 FOREIGN KEY (player2_id) REFERENCES users (user_id) ON DELETE SET NULL,
    CONSTRAINT fk_matches_winner FOREIGN KEY (winner_id) REFERENCES users (user_id) ON DELETE SET NULL,
    INDEX idx_matches_player1 (player1_id, ended_at),
    INDEX idx_matches_player2 (player2_id, ended_at),
    INDEX idx_matches_guest1 (player1_guest_key),
    INDEX idx_matches_guest2 (player2_guest_key),
    INDEX idx_matches_status (status)
);

-- Achievements a player has earned (each at most once).
CREATE TABLE IF NOT EXISTS user_achievements (
    user_id           INT          NOT NULL,
    achievement_code  VARCHAR(40)  NOT NULL,
    earned_at         DATETIME     NOT NULL,
    PRIMARY KEY (user_id, achievement_code),
    CONSTRAINT fk_achievements_user FOREIGN KEY (user_id) REFERENCES users (user_id) ON DELETE CASCADE
);

-- Registered players currently waiting for an opponent (a mirror of the in-memory queues).
CREATE TABLE IF NOT EXISTS matchmaking_queue (
    user_id     INT          NOT NULL,
    game_mode   VARCHAR(10)  NOT NULL,
    difficulty  VARCHAR(10)  NOT NULL,
    queued_at   DATETIME     NOT NULL,
    PRIMARY KEY (user_id),
    CONSTRAINT fk_queue_user FOREIGN KEY (user_id) REFERENCES users (user_id) ON DELETE CASCADE
);

-- One-time password reset links (only a hash of each token is stored).
CREATE TABLE IF NOT EXISTS password_reset_tokens (
    token_hash  CHAR(64)  NOT NULL,
    user_id     INT       NOT NULL,
    expires_at  DATETIME  NOT NULL,
    used_at     DATETIME  NULL,
    created_at  DATETIME  NOT NULL,
    PRIMARY KEY (token_hash),
    CONSTRAINT fk_reset_user FOREIGN KEY (user_id) REFERENCES users (user_id) ON DELETE CASCADE
);

-- Server settings generated once and kept across restarts (e.g. the "keep me signed in" signing key).
CREATE TABLE IF NOT EXISTS app_settings (
    setting_name   VARCHAR(64)   NOT NULL,
    setting_value  VARCHAR(255)  NOT NULL,
    PRIMARY KEY (setting_name)
);
