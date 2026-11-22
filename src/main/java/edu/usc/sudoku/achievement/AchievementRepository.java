package edu.usc.sudoku.achievement;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.Map;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Spring JDBC access to {@code user_achievements}. */
@Repository
public class AchievementRepository {

    private final JdbcClient jdbc;

    public AchievementRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Earned achievement codes and when each was earned. */
    public Map<String, Instant> earned(long userId) {
        Map<String, Instant> earned = new HashMap<>();
        jdbc.sql("SELECT achievement_code, earned_at FROM user_achievements WHERE user_id = :uid")
                .param("uid", userId)
                .query((rs, i) -> earned.put(rs.getString("achievement_code"),
                        rs.getObject("earned_at", LocalDateTime.class).toInstant(ZoneOffset.UTC)))
                .list();
        return earned;
    }

    /**
     * Records an achievement unless the player already has it.
     *
     * @return {@code true} if this call awarded it
     */
    public boolean award(long userId, String code, LocalDateTime earnedAt) {
        return jdbc.sql("INSERT IGNORE INTO user_achievements (user_id, achievement_code, earned_at) "
                        + "VALUES (:uid, :code, :at)")
                .param("uid", userId).param("code", code).param("at", earnedAt).update() == 1;
    }
}
