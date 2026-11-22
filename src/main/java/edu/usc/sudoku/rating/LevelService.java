package edu.usc.sudoku.rating;

import edu.usc.sudoku.puzzle.Difficulty;

/**
 * Experience and levels. Players earn XP for every match they complete (more for winning and for
 * harder puzzles) and for solving practice puzzles. Reaching level {@code n + 1} from level {@code n}
 * takes {@code 100 * n} XP, so early levels come quickly and later ones take longer.
 */
public final class LevelService {

    public static final int XP_STEP = 100;

    /** How a match ended from one player's point of view. */
    public enum MatchOutcome { WIN, DRAW, LOSS, QUIT }

    private LevelService() {
    }

    public static LevelInfo levelFor(int totalXp) {
        if (totalXp < 0) {
            throw new IllegalArgumentException("XP cannot be negative.");
        }
        int level = 1;
        int remaining = totalXp;
        while (remaining >= xpToAdvance(level)) {
            remaining -= xpToAdvance(level);
            level++;
        }
        return new LevelInfo(level, remaining, xpToAdvance(level), totalXp);
    }

    /** XP needed to go from {@code level} to {@code level + 1}. */
    public static int xpToAdvance(int level) {
        return XP_STEP * level;
    }

    /** Base XP for finishing a match: easy 40, medium 60, hard 80. */
    public static int baseXp(Difficulty difficulty) {
        return switch (difficulty) {
            case EASY -> 40;
            case MEDIUM -> 60;
            case HARD -> 80;
        };
    }

    /**
     * XP for a completed match: a win earns double the base, a draw one and a half times, a loss the
     * base, and a player who forfeits or abandons earns nothing.
     */
    public static int matchXp(Difficulty difficulty, MatchOutcome outcome) {
        int base = baseXp(difficulty);
        return switch (outcome) {
            case WIN -> base * 2;
            case DRAW -> base * 3 / 2;
            case LOSS -> base;
            case QUIT -> 0;
        };
    }

    /** XP for solving a practice puzzle: half the match base. */
    public static int practiceXp(Difficulty difficulty) {
        return baseXp(difficulty) / 2;
    }
}
