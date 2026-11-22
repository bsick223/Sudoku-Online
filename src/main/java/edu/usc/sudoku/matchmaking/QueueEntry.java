package edu.usc.sudoku.matchmaking;

import edu.usc.sudoku.match.GameMode;
import edu.usc.sudoku.player.Player;
import edu.usc.sudoku.puzzle.Difficulty;

/**
 * A player waiting for an opponent. {@code sequence} breaks ties between players who joined in the
 * same millisecond, so "who joined first" is always well defined.
 */
public record QueueEntry(Player player, GameMode mode, Difficulty difficulty, long queuedAtMillis, long sequence) {

    public String playerId() {
        return player.getPlayerID();
    }

    public int rating() {
        return player.getEloRating();
    }
}
