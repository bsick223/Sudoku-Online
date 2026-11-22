package edu.usc.sudoku.puzzle;

import java.util.Locale;

/**
 * Puzzle difficulty, defined by how many starting numbers (clues) remain on the board.
 * Ranges follow the Detailed Design: easy 36-45, medium 27-35, hard 22-26.
 */
public enum Difficulty {
    EASY(36, 45),
    MEDIUM(27, 35),
    HARD(22, 26);

    private final int minClues;
    private final int maxClues;

    Difficulty(int minClues, int maxClues) {
        this.minClues = minClues;
        this.maxClues = maxClues;
    }

    public int getMinClues() {
        return minClues;
    }

    public int getMaxClues() {
        return maxClues;
    }

    /** Lower-case identifier used in the API, the database and the UI ("easy", "medium", "hard"). */
    public String id() {
        return name().toLowerCase(Locale.ROOT);
    }

    /**
     * Parses an identifier such as "easy" or "HARD".
     *
     * @throws IllegalArgumentException if the value is missing or unknown
     */
    public static Difficulty fromId(String value) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("Choose a difficulty: easy, medium, or hard.");
        }
        for (Difficulty difficulty : values()) {
            if (difficulty.id().equalsIgnoreCase(value.trim())) {
                return difficulty;
            }
        }
        throw new IllegalArgumentException("Unknown difficulty \"" + value + "\". Choose easy, medium, or hard.");
    }
}
