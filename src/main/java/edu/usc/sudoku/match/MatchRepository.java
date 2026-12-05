package edu.usc.sudoku.match;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Repository;

import edu.usc.sudoku.player.GuestPlayer;
import edu.usc.sudoku.player.Player;
import edu.usc.sudoku.player.RegisteredPlayer;
import edu.usc.sudoku.puzzle.Difficulty;
import edu.usc.sudoku.puzzle.SudokuPuzzle;

/** Spring JDBC access to the {@code matches} table. All times are UTC. */
@Repository
public class MatchRepository {

    /** Final state of a match, written once when it ends. */
    public record Completion(String status, Long winnerUserId, Integer winnerSlot, String endReason,
                             String player1Board, String player2Board, int player1Mistakes, int player2Mistakes,
                             int player1Xp, int player2Xp, long durationMillis, LocalDateTime endedAt) {
    }

    /** One finished game from a player's point of view (input to statistics and achievements). */
    public record GameRecord(GameMode mode, Difficulty difficulty, String endReason, int mySlot, Integer winnerSlot,
                             long durationMillis, int mistakes, Instant endedAt) {

        public boolean isPractice() {
            return mode == GameMode.PRACTICE;
        }

        public boolean won() {
            return !isPractice() && winnerSlot != null && winnerSlot == mySlot;
        }

        public boolean lost() {
            return !isPractice() && winnerSlot != null && winnerSlot != mySlot;
        }

        public boolean drew() {
            return !isPractice() && winnerSlot == null && !"abandoned".equals(endReason);
        }

        /** Whether this player finished the puzzle: a solved practice puzzle or a win by solving. */
        public boolean solvedPuzzle() {
            return isPractice() || (won() && "solved".equals(endReason));
        }
    }

    /** One row of a player's match history. */
    public record HistoryRow(long matchId, String mode, String difficulty, String result, String endReason,
                             String opponent, String opponentAvatar, Instant endedAt, Long durationMillis,
                             Integer ratingAfter, Integer ratingChange, int xp, int mistakes) {
    }

    /** History filters; {@code null} means "any". */
    public record HistoryFilter(String result, GameMode mode, Difficulty difficulty, LocalDateTime since) {
    }

    private static final String SLOT = "CASE WHEN m.player1_id = :uid THEN 1 ELSE 2 END";
    private static final String FINISHED = "m.status IN ('completed', 'abandoned')";

    private final JdbcClient jdbc;

    public MatchRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Creates the row for a newly paired match (status "waiting") and returns its ID. */
    public long insertMatch(GameMode mode, Difficulty difficulty, Player player1, Player player2, SudokuPuzzle puzzle,
                            Integer rating1, Integer rating2, LocalDateTime createdAt) {
        KeyHolder keys = new GeneratedKeyHolder();
        jdbc.sql("""
                        INSERT INTO matches (game_mode, difficulty, status,
                                             player1_id, player1_guest_key, player1_name,
                                             player2_id, player2_guest_key, player2_name,
                                             starting_board, solution_board, player1_board, player2_board,
                                             player1_rating_before, player2_rating_before, created_at)
                        VALUES (:mode, :difficulty, 'waiting', :p1, :g1, :n1, :p2, :g2, :n2,
                                :start, :solution, :start, :start, :r1, :r2, :created)""")
                .param("mode", mode.id())
                .param("difficulty", difficulty.id())
                .param("p1", userId(player1))
                .param("g1", guestKey(player1))
                .param("n1", player1.getUsername())
                .param("p2", userId(player2))
                .param("g2", guestKey(player2))
                .param("n2", player2.getUsername())
                .param("start", puzzle.givensString())
                .param("solution", puzzle.solutionString())
                .param("r1", rating1)
                .param("r2", rating2)
                .param("created", createdAt)
                .update(keys, "match_id");
        return keys.getKey().longValue();
    }

    public int markStarted(long matchId, LocalDateTime startedAt) {
        return jdbc.sql("UPDATE matches SET status = 'in_progress', started_at = :started "
                        + "WHERE match_id = :id AND status = 'waiting'")
                .param("started", startedAt).param("id", matchId).update();
    }

    /**
     * Writes the final state if the match has not been recorded yet.
     *
     * @return 1 if this call recorded the match, 0 if it was already recorded (duplicate delivery)
     */
    public int complete(long matchId, Completion c) {
        return jdbc.sql("""
                        UPDATE matches
                           SET status = :status, winner_id = :winner, winner_slot = :slot, end_reason = :reason,
                               player1_board = :b1, player2_board = :b2,
                               player1_mistakes = :m1, player2_mistakes = :m2,
                               player1_xp = :x1, player2_xp = :x2,
                               duration_ms = :duration, ended_at = :ended
                         WHERE match_id = :id AND status IN ('waiting', 'in_progress')""")
                .param("status", c.status())
                .param("winner", c.winnerUserId())
                .param("slot", c.winnerSlot())
                .param("reason", c.endReason())
                .param("b1", c.player1Board())
                .param("b2", c.player2Board())
                .param("m1", c.player1Mistakes())
                .param("m2", c.player2Mistakes())
                .param("x1", c.player1Xp())
                .param("x2", c.player2Xp())
                .param("duration", c.durationMillis())
                .param("ended", c.endedAt())
                .param("id", matchId)
                .update();
    }

    public int setRatings(long matchId, int before1, int after1, int before2, int after2) {
        return jdbc.sql("""
                        UPDATE matches SET player1_rating_before = :b1, player1_rating_after = :a1,
                                           player2_rating_before = :b2, player2_rating_after = :a2
                         WHERE match_id = :id""")
                .param("b1", before1).param("a1", after1).param("b2", before2).param("a2", after2)
                .param("id", matchId).update();
    }

    /** Saves a solved practice puzzle as a completed single-player row. */
    public long insertPractice(Player player, SudokuPuzzle puzzle, String board, int mistakes, int xp,
                               long durationMillis, LocalDateTime startedAt, LocalDateTime endedAt) {
        KeyHolder keys = new GeneratedKeyHolder();
        jdbc.sql("""
                        INSERT INTO matches (game_mode, difficulty, status, player1_id, player1_guest_key, player1_name,
                                             starting_board, solution_board, player1_board, winner_id, winner_slot,
                                             end_reason, player1_mistakes, player1_xp, duration_ms,
                                             created_at, started_at, ended_at)
                        VALUES ('practice', :difficulty, 'completed', :p1, :g1, :n1, :start, :solution, :board,
                                :p1, 1, 'solved', :mistakes, :xp, :duration, :started, :started, :ended)""")
                .param("difficulty", puzzle.getDifficulty().id())
                .param("p1", userId(player))
                .param("g1", guestKey(player))
                .param("n1", player.getUsername())
                .param("start", puzzle.givensString())
                .param("solution", puzzle.solutionString())
                .param("board", board)
                .param("mistakes", mistakes)
                .param("xp", xp)
                .param("duration", durationMillis)
                .param("started", startedAt)
                .param("ended", endedAt)
                .update(keys, "match_id");
        return keys.getKey().longValue();
    }

    /** Matches interrupted by a server restart can never finish; mark them cancelled. */
    public int cancelUnfinished(LocalDateTime now) {
        return jdbc.sql("UPDATE matches SET status = 'cancelled', ended_at = :now "
                        + "WHERE status IN ('waiting', 'in_progress')")
                .param("now", now).update();
    }

    public int cancel(long matchId, LocalDateTime now) {
        return jdbc.sql("UPDATE matches SET status = 'cancelled', ended_at = :now "
                        + "WHERE match_id = :id AND status IN ('waiting', 'in_progress')")
                .param("now", now).param("id", matchId).update();
    }

    /** Moves a guest's games to their new account. */
    public int reassignGuest(String guestKey, long userId) {
        int moved = jdbc.sql("""
                        UPDATE matches
                           SET winner_id = CASE WHEN winner_slot = 1 THEN :uid ELSE winner_id END,
                               player1_id = :uid, player1_guest_key = NULL
                         WHERE player1_guest_key = :key""")
                .param("uid", userId).param("key", guestKey).update();
        moved += jdbc.sql("""
                        UPDATE matches
                           SET winner_id = CASE WHEN winner_slot = 2 THEN :uid ELSE winner_id END,
                               player2_id = :uid, player2_guest_key = NULL
                         WHERE player2_guest_key = :key""")
                .param("uid", userId).param("key", guestKey).update();
        return moved;
    }

    public String status(long matchId) {
        return jdbc.sql("SELECT status FROM matches WHERE match_id = :id").param("id", matchId)
                .query(String.class).optional().orElse(null);
    }

    // ------------------------------------------------------------------------------------ reads

    public List<GameRecord> gamesForUser(long userId) {
        return jdbc.sql("""
                        SELECT m.game_mode, m.difficulty, m.end_reason, m.winner_slot, m.duration_ms, m.ended_at,
                               %s AS my_slot,
                               CASE WHEN m.player1_id = :uid THEN m.player1_mistakes ELSE m.player2_mistakes END AS my_mistakes
                          FROM matches m
                         WHERE (m.player1_id = :uid OR m.player2_id = :uid) AND %s""".formatted(SLOT, FINISHED))
                .param("uid", userId)
                .query(MatchRepository::mapGame)
                .list();
    }

    public List<GameRecord> gamesForGuest(String guestKey) {
        return jdbc.sql("""
                        SELECT m.game_mode, m.difficulty, m.end_reason, m.winner_slot, m.duration_ms, m.ended_at,
                               CASE WHEN m.player1_guest_key = :key THEN 1 ELSE 2 END AS my_slot,
                               CASE WHEN m.player1_guest_key = :key THEN m.player1_mistakes ELSE m.player2_mistakes END AS my_mistakes
                          FROM matches m
                         WHERE (m.player1_guest_key = :key OR m.player2_guest_key = :key) AND %s""".formatted(FINISHED))
                .param("key", guestKey)
                .query(MatchRepository::mapGame)
                .list();
    }

    public List<HistoryRow> history(long userId, HistoryFilter filter, int limit, int offset) {
        String sql = """
                SELECT m.match_id, m.game_mode, m.difficulty, m.end_reason, m.ended_at, m.duration_ms, m.winner_slot,
                       %s AS my_slot,
                       m.player1_name, m.player2_name,
                       u1.username AS u1_name, u1.avatar AS u1_avatar, u2.username AS u2_name, u2.avatar AS u2_avatar,
                       m.player1_rating_before, m.player1_rating_after, m.player2_rating_before, m.player2_rating_after,
                       m.player1_xp, m.player2_xp, m.player1_mistakes, m.player2_mistakes
                  FROM matches m
                  LEFT JOIN users u1 ON u1.user_id = m.player1_id
                  LEFT JOIN users u2 ON u2.user_id = m.player2_id
                 WHERE (m.player1_id = :uid OR m.player2_id = :uid) AND %s %s
                 ORDER BY m.ended_at DESC, m.match_id DESC
                 LIMIT :limit OFFSET :offset""".formatted(SLOT, FINISHED, filterSql(filter));
        JdbcClient.StatementSpec spec = bindFilter(jdbc.sql(sql).param("uid", userId), filter)
                .param("limit", limit).param("offset", offset);
        return spec.query(MatchRepository::mapHistory).list();
    }

    public long countHistory(long userId, HistoryFilter filter) {
        String sql = "SELECT COUNT(*) FROM matches m WHERE (m.player1_id = :uid OR m.player2_id = :uid) AND "
                + FINISHED + " " + filterSql(filter);
        return bindFilter(jdbc.sql(sql).param("uid", userId), filter).query(Long.class).single();
    }

    /** Builds filter clauses from fixed SQL fragments; values are always bound as parameters. */
    private static String filterSql(HistoryFilter filter) {
        StringBuilder sql = new StringBuilder();
        if (filter.mode() == GameMode.RANKED) {
            sql.append(" AND m.game_mode IN ('ranked', 'shared')"); // "ranked" covers both board styles
        } else if (filter.mode() != null) {
            sql.append(" AND m.game_mode = :mode");
        }
        if (filter.difficulty() != null) {
            sql.append(" AND m.difficulty = :difficulty");
        }
        if (filter.since() != null) {
            sql.append(" AND m.ended_at >= :since");
        }
        if ("wins".equals(filter.result())) {
            sql.append(" AND m.game_mode <> 'practice' AND m.winner_slot = ").append(SLOT);
        } else if ("losses".equals(filter.result())) {
            sql.append(" AND m.game_mode <> 'practice' AND m.winner_slot IS NOT NULL AND m.winner_slot <> ").append(SLOT);
        }
        return sql.toString();
    }

    private static JdbcClient.StatementSpec bindFilter(JdbcClient.StatementSpec spec, HistoryFilter filter) {
        if (filter.mode() != null && filter.mode() != GameMode.RANKED) {
            spec = spec.param("mode", filter.mode().id());
        }
        if (filter.difficulty() != null) {
            spec = spec.param("difficulty", filter.difficulty().id());
        }
        if (filter.since() != null) {
            spec = spec.param("since", filter.since());
        }
        return spec;
    }

    private static GameRecord mapGame(ResultSet rs, int row) throws SQLException {
        int winner = rs.getInt("winner_slot");
        Integer winnerSlot = rs.wasNull() ? null : winner;
        return new GameRecord(
                GameMode.fromId(rs.getString("game_mode")),
                Difficulty.fromId(rs.getString("difficulty")),
                rs.getString("end_reason"),
                rs.getInt("my_slot"),
                winnerSlot,
                rs.getLong("duration_ms"),
                rs.getInt("my_mistakes"),
                instant(rs, "ended_at"));
    }

    private static HistoryRow mapHistory(ResultSet rs, int row) throws SQLException {
        int mySlot = rs.getInt("my_slot");
        int other = mySlot == 1 ? 2 : 1;
        int winner = rs.getInt("winner_slot");
        Integer winnerSlot = rs.wasNull() ? null : winner;
        String mode = rs.getString("game_mode");
        String endReason = rs.getString("end_reason");
        String result;
        if ("practice".equals(mode)) {
            result = "solved";
        } else if (winnerSlot == null) {
            result = "abandoned".equals(endReason) ? "no_contest" : "draw";
        } else {
            result = winnerSlot == mySlot ? "win" : "loss";
        }
        String opponent = null;
        String opponentAvatar = null;
        if (!"practice".equals(mode)) {
            String current = rs.getString("u" + other + "_name");
            opponent = current != null ? current : rs.getString("player" + other + "_name");
            opponentAvatar = current != null ? rs.getString("u" + other + "_avatar") : "guest";
        }
        Integer before = nullableInt(rs, "player" + mySlot + "_rating_before");
        Integer after = nullableInt(rs, "player" + mySlot + "_rating_after");
        long durationValue = rs.getLong("duration_ms");
        Long duration = rs.wasNull() ? null : durationValue;
        return new HistoryRow(
                rs.getLong("match_id"),
                mode,
                rs.getString("difficulty"),
                result,
                endReason,
                opponent,
                opponentAvatar,
                instant(rs, "ended_at"),
                duration,
                after,
                before != null && after != null ? after - before : null,
                rs.getInt("player" + mySlot + "_xp"),
                rs.getInt("player" + mySlot + "_mistakes"));
    }

    private static Integer nullableInt(ResultSet rs, String column) throws SQLException {
        int value = rs.getInt(column);
        return rs.wasNull() ? null : value;
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        LocalDateTime time = rs.getObject(column, LocalDateTime.class);
        return time == null ? null : time.toInstant(ZoneOffset.UTC);
    }

    private static Long userId(Player player) {
        return player instanceof RegisteredPlayer registered ? registered.getUserId() : null;
    }

    private static String guestKey(Player player) {
        return player instanceof GuestPlayer guest ? guest.getGuestKey() : null;
    }
}
