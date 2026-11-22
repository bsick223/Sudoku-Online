package edu.usc.sudoku.match;

import java.util.List;

import edu.usc.sudoku.achievement.AchievementView;
import edu.usc.sudoku.rating.LevelInfo;

/**
 * What a finished game meant for one player: rating movement (ranked only), XP and level, and any
 * achievements unlocked by it.
 *
 * @param result       "win", "loss", "draw", "no_contest" or "solved" (practice)
 * @param ratingBefore rating before the match, or {@code null} if the match was unranked
 * @param ratingAfter  rating after the match, or {@code null} if unranked
 * @param xpGained     XP awarded for this game
 * @param level        level after the XP was added
 * @param achievements achievements unlocked by this game (empty for guests)
 */
public record PlayerOutcome(String result, Integer ratingBefore, Integer ratingAfter, int xpGained,
                            LevelInfo level, List<AchievementView> achievements) {

    public Integer ratingChange() {
        return ratingBefore == null || ratingAfter == null ? null : ratingAfter - ratingBefore;
    }
}
