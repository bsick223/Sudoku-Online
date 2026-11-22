package edu.usc.sudoku.account;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Repository;

import edu.usc.sudoku.puzzle.Difficulty;

/** Spring JDBC access to the {@code users} table. */
@Repository
public class UserRepository {

    /** Values for a new account. Times are UTC. */
    public record NewUser(String username, String displayName, String email, String passwordHash,
                          String avatar, String theme, String accent, String keybindPreset, String keybindsJson,
                          boolean timerEnabled, int xp, LocalDateTime createdAt) {
    }

    /** Values written by a profile save, all in one statement so the save is all-or-nothing. */
    public record ProfileValues(String username, String displayName, String avatar, String theme, String accent,
                                String keybindPreset, String keybindsJson, boolean timerEnabled) {
    }

    /** A player's rating in one difficulty, as listed on the leaderboard. */
    public record RatingRow(long userId, String username, String displayName, String avatar, int rating) {
    }

    static final RowMapper<UserAccount> MAPPER = UserRepository::map;

    private static final String COLUMNS = """
            user_id, username, display_name, email, password_hash, avatar, board_theme, accent_color,
            keybind_preset, keybinds, timer_enabled, rating_easy, rating_medium, rating_hard, xp, creation_date""";

    private final JdbcClient jdbc;

    public UserRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public long insert(NewUser user) {
        KeyHolder keys = new GeneratedKeyHolder();
        jdbc.sql("""
                        INSERT INTO users (username, username_key, display_name, email, email_key, password_hash,
                                           avatar, board_theme, accent_color, keybind_preset, keybinds, timer_enabled,
                                           xp, creation_date)
                        VALUES (:username, :usernameKey, :displayName, :email, :emailKey, :passwordHash,
                                :avatar, :theme, :accent, :preset, :keybinds, :timer, :xp, :created)""")
                .param("username", user.username())
                .param("usernameKey", key(user.username()))
                .param("displayName", user.displayName())
                .param("email", user.email())
                .param("emailKey", user.email() == null ? null : key(user.email()))
                .param("passwordHash", user.passwordHash())
                .param("avatar", user.avatar())
                .param("theme", user.theme())
                .param("accent", user.accent())
                .param("preset", user.keybindPreset())
                .param("keybinds", user.keybindsJson())
                .param("timer", user.timerEnabled())
                .param("xp", user.xp())
                .param("created", user.createdAt())
                .update(keys, "user_id");
        return keys.getKey().longValue();
    }

    public Optional<UserAccount> findById(long userId) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM users WHERE user_id = :id")
                .param("id", userId).query(MAPPER).optional();
    }

    /** Case-insensitive: "SUDOKU_OM" finds "sudoku_om". */
    public Optional<UserAccount> findByUsername(String username) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM users WHERE username_key = :key")
                .param("key", key(username)).query(MAPPER).optional();
    }

    public Optional<UserAccount> findByEmail(String email) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM users WHERE email_key = :key")
                .param("key", key(email)).query(MAPPER).optional();
    }

    /** Whether another account (not {@code exceptUserId}) already uses this username, ignoring case. */
    public boolean usernameTaken(String username, Long exceptUserId) {
        return jdbc.sql("SELECT COUNT(*) FROM users WHERE username_key = :key AND user_id <> :except")
                .param("key", key(username))
                .param("except", exceptUserId == null ? -1L : exceptUserId)
                .query(Long.class).single() > 0;
    }

    public boolean emailTaken(String email, Long exceptUserId) {
        return jdbc.sql("SELECT COUNT(*) FROM users WHERE email_key = :key AND user_id <> :except")
                .param("key", key(email))
                .param("except", exceptUserId == null ? -1L : exceptUserId)
                .query(Long.class).single() > 0;
    }

    public int updateProfile(long userId, ProfileValues values) {
        return jdbc.sql("""
                        UPDATE users
                           SET username = :username, username_key = :usernameKey, display_name = :displayName,
                               avatar = :avatar, board_theme = :theme, accent_color = :accent,
                               keybind_preset = :preset, keybinds = :keybinds, timer_enabled = :timer
                         WHERE user_id = :id""")
                .param("username", values.username())
                .param("usernameKey", key(values.username()))
                .param("displayName", values.displayName())
                .param("avatar", values.avatar())
                .param("theme", values.theme())
                .param("accent", values.accent())
                .param("preset", values.keybindPreset())
                .param("keybinds", values.keybindsJson())
                .param("timer", values.timerEnabled())
                .param("id", userId)
                .update();
    }

    public int updatePassword(long userId, String passwordHash) {
        return jdbc.sql("UPDATE users SET password_hash = :hash WHERE user_id = :id")
                .param("hash", passwordHash).param("id", userId).update();
    }

    public int addXp(long userId, int xp) {
        return jdbc.sql("UPDATE users SET xp = xp + :xp WHERE user_id = :id")
                .param("xp", xp).param("id", userId).update();
    }

    public int getXp(long userId) {
        return jdbc.sql("SELECT xp FROM users WHERE user_id = :id").param("id", userId).query(Integer.class).single();
    }

    /**
     * Reads and row-locks the given players' ratings for a difficulty until the transaction ends, so
     * concurrent match results cannot overwrite each other. Rows are locked in ID order to avoid
     * deadlocks.
     */
    public Map<Long, Integer> lockRatings(Difficulty difficulty, long firstUserId, long secondUserId) {
        Map<Long, Integer> ratings = new HashMap<>();
        jdbc.sql("SELECT user_id, " + ratingColumn(difficulty) + " AS rating FROM users "
                        + "WHERE user_id IN (:first, :second) ORDER BY user_id FOR UPDATE")
                .param("first", firstUserId)
                .param("second", secondUserId)
                .query((rs, i) -> ratings.put(rs.getLong("user_id"), rs.getInt("rating")))
                .list();
        return ratings;
    }

    public int setRating(long userId, Difficulty difficulty, int rating) {
        return jdbc.sql("UPDATE users SET " + ratingColumn(difficulty) + " = :rating WHERE user_id = :id")
                .param("rating", rating).param("id", userId).update();
    }

    /** Every registered player's rating for one difficulty (leaderboard input). */
    public List<RatingRow> ratings(Difficulty difficulty) {
        return jdbc.sql("SELECT user_id, username, display_name, avatar, " + ratingColumn(difficulty)
                        + " AS rating FROM users")
                .query((rs, i) -> new RatingRow(rs.getLong("user_id"), rs.getString("username"),
                        rs.getString("display_name"), rs.getString("avatar"), rs.getInt("rating")))
                .list();
    }

    public long count() {
        return jdbc.sql("SELECT COUNT(*) FROM users").query(Long.class).single();
    }

    /** Column names come only from this fixed mapping, never from user input. */
    static String ratingColumn(Difficulty difficulty) {
        return switch (difficulty) {
            case EASY -> "rating_easy";
            case MEDIUM -> "rating_medium";
            case HARD -> "rating_hard";
        };
    }

    static String key(String value) {
        return value.trim().toLowerCase(Locale.ROOT);
    }

    private static UserAccount map(ResultSet rs, int row) throws SQLException {
        LocalDateTime created = rs.getObject("creation_date", LocalDateTime.class);
        return new UserAccount(
                rs.getLong("user_id"),
                rs.getString("username"),
                rs.getString("display_name"),
                rs.getString("email"),
                rs.getString("password_hash"),
                rs.getString("avatar"),
                rs.getString("board_theme"),
                rs.getString("accent_color"),
                rs.getString("keybind_preset"),
                rs.getString("keybinds"),
                rs.getBoolean("timer_enabled"),
                rs.getInt("rating_easy"),
                rs.getInt("rating_medium"),
                rs.getInt("rating_hard"),
                rs.getInt("xp"),
                created == null ? null : created.toInstant(ZoneOffset.UTC));
    }
}
