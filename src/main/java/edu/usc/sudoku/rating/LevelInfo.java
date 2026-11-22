package edu.usc.sudoku.rating;

/**
 * A player's level and progress toward the next one.
 *
 * @param level          current level, starting at 1
 * @param xpIntoLevel    XP earned since reaching the current level
 * @param xpForNextLevel XP needed to go from the current level to the next
 * @param totalXp        lifetime XP
 */
public record LevelInfo(int level, int xpIntoLevel, int xpForNextLevel, int totalXp) {

    /** Progress toward the next level, 0.0 to 1.0. */
    public double progress() {
        return xpForNextLevel == 0 ? 0.0 : (double) xpIntoLevel / xpForNextLevel;
    }
}
