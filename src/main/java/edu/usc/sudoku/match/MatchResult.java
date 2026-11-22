package edu.usc.sudoku.match;

import edu.usc.sudoku.player.Player;

/**
 * The decided outcome of a match. {@code winner} and {@code loser} are {@code null} for a draw
 * (equal progress at the time limit) or a no-contest (both players abandoned).
 */
public final class MatchResult {

    private final Player winner;
    private final Player loser;
    private final long completionTime;
    private final EndReason reason;

    public MatchResult(Player win, Player lose, long time) {
        this(win, lose, time, EndReason.SOLVED);
    }

    public MatchResult(Player win, Player lose, long time, EndReason reason) {
        if ((win == null) != (lose == null)) {
            throw new IllegalArgumentException("A result needs both a winner and a loser, or neither.");
        }
        this.winner = win;
        this.loser = lose;
        this.completionTime = Math.max(0, time);
        this.reason = reason;
    }

    public static MatchResult draw(long time, EndReason reason) {
        return new MatchResult(null, null, time, reason);
    }

    public Player getWinner() {
        return winner;
    }

    public Player getLoser() {
        return loser;
    }

    /** Match duration in milliseconds, from the start of play to the deciding event. */
    public long getCompletionTime() {
        return completionTime;
    }

    public EndReason getReason() {
        return reason;
    }

    public boolean isDraw() {
        return winner == null;
    }

    /** Both players left: nobody wins, ratings are unchanged and no XP is awarded. */
    public boolean isNoContest() {
        return winner == null && reason == EndReason.ABANDONED;
    }

    @Override
    public String toString() {
        return isDraw() ? "MatchResult[draw, " + reason.id() + "]"
                : "MatchResult[" + winner.getUsername() + " beat " + loser.getUsername() + ", " + reason.id() + "]";
    }
}
