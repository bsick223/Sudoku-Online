package edu.usc.sudoku.match;

import java.util.Locale;

/**
 * How a game counts. Ranked matches change the players' ratings and require an account; they are
 * played either on individual boards ({@code RANKED}) or on one board that both players fill in
 * ({@code SHARED}, "ranked on a shared board"). Casual matches are open to guests and only award XP;
 * practice is a solo puzzle.
 */
public enum GameMode {
    RANKED,
    CASUAL,
    SHARED,
    PRACTICE;

    /** Whether results change ratings (and so need two registered players). */
    public boolean isRated() {
        return this == RANKED || this == SHARED;
    }

    public String id() {
        return name().toLowerCase(Locale.ROOT);
    }

    public static GameMode fromId(String value) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("Choose a game mode: ranked, casual, shared, or practice.");
        }
        for (GameMode mode : values()) {
            if (mode.id().equalsIgnoreCase(value.trim())) {
                return mode;
            }
        }
        throw new IllegalArgumentException("Unknown game mode \"" + value + "\".");
    }
}
