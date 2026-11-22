package edu.usc.sudoku.matchmaking;

import java.time.LocalDateTime;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Mirrors registered players' queue membership into {@code matchmaking_queue} (Detailed Design,
 * table 3) so the host can see who is waiting. The authoritative queues live in memory.
 */
@Repository
public class QueueRepository {

    private final JdbcClient jdbc;

    public QueueRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public void upsert(long userId, String mode, String difficulty, LocalDateTime queuedAt) {
        jdbc.sql("DELETE FROM matchmaking_queue WHERE user_id = :uid").param("uid", userId).update();
        jdbc.sql("INSERT INTO matchmaking_queue (user_id, game_mode, difficulty, queued_at) "
                        + "VALUES (:uid, :mode, :difficulty, :at)")
                .param("uid", userId).param("mode", mode).param("difficulty", difficulty).param("at", queuedAt)
                .update();
    }

    public void remove(long userId) {
        jdbc.sql("DELETE FROM matchmaking_queue WHERE user_id = :uid").param("uid", userId).update();
    }

    public int clear() {
        return jdbc.sql("DELETE FROM matchmaking_queue").update();
    }

    public long count() {
        return jdbc.sql("SELECT COUNT(*) FROM matchmaking_queue").query(Long.class).single();
    }
}
