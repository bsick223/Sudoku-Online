package edu.usc.sudoku.match;

import java.util.Map;

/**
 * A live game a player is in: a {@link CompetitiveMatch} or a {@link PracticeSession}. Methods are
 * called from WebSocket threads and must return quickly; the session's own thread does the work.
 */
public interface GameSession {

    String getSessionId();

    boolean involves(String playerId);

    /** Queues an answer (1-9). Immediately rejected moves are reported to the player by the session. */
    boolean submitMove(String playerId, int row, int col, int value);

    /** Queues an erase. */
    boolean submitErase(String playerId, int row, int col);

    /** The player gives up (competitive) or leaves (practice). */
    void forfeit(String playerId);

    void playerDisconnected(String playerId);

    void playerReconnected(String playerId);

    /** Answers "allow previews?" before a match starts. */
    default void votePreviews(String playerId, boolean allow) {
        throw new IllegalStateException("Previews aren't available in this game.");
    }

    /** Asks for a preview of the opponent's board. */
    default void requestPreview(String playerId) {
        throw new IllegalStateException("Previews aren't available in this game.");
    }

    /** Everything a client needs to redraw the game after a reload. */
    Map<String, Object> stateFor(String playerId);

    boolean isOver();
}
