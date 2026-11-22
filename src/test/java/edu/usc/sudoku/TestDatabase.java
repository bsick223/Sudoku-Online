package edu.usc.sudoku;

import org.springframework.jdbc.core.simple.JdbcClient;

/** Empties every game table (children first) so each test starts from a clean database. */
public final class TestDatabase {

    private TestDatabase() {
    }

    public static void reset(JdbcClient jdbc) {
        for (String table : new String[] {"user_achievements", "matchmaking_queue", "password_reset_tokens", "matches",
                "guests", "users"}) {
            jdbc.sql("DELETE FROM " + table).update();
        }
    }
}
