package edu.usc.sudoku.match;

import java.util.Locale;

/** Why a match ended. */
public enum EndReason {
    /** A player correctly completed the puzzle first. */
    SOLVED,
    /** A player gave up. */
    FORFEIT,
    /** A player disconnected and did not return within the grace period. */
    ABANDONED,
    /** The time limit expired; the player with more correct cells wins. */
    TIME_LIMIT;

    public String id() {
        return name().toLowerCase(Locale.ROOT);
    }
}
