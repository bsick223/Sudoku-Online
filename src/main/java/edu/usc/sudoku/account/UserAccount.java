package edu.usc.sudoku.account;

import java.time.Instant;

import edu.usc.sudoku.puzzle.Difficulty;

/** A row of the {@code users} table. */
public record UserAccount(
        long id,
        String username,
        String displayName,
        String email,
        String passwordHash,
        String avatar,
        String theme,
        String accent,
        String keybindPreset,
        String keybindsJson,
        boolean timerEnabled,
        int ratingEasy,
        int ratingMedium,
        int ratingHard,
        int xp,
        Instant createdAt) {

    public int rating(Difficulty difficulty) {
        return switch (difficulty) {
            case EASY -> ratingEasy;
            case MEDIUM -> ratingMedium;
            case HARD -> ratingHard;
        };
    }

    public int bestRating() {
        return Math.max(ratingEasy, Math.max(ratingMedium, ratingHard));
    }
}
