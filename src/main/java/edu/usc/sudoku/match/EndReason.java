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
    /** The time limit expired; the player with more correct cells (shared board: the higher score) wins. */
    TIME_LIMIT,
    /** Shared board: every cell was claimed; the higher score wins. */
    BOARD_FULL;

    public String id() {
        return name().toLowerCase(Locale.ROOT);
    }
}
