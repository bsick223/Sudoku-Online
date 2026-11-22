package edu.usc.sudoku.achievement;

import java.time.Instant;

/** An achievement as shown to a player, with their progress toward it. */
public record AchievementView(String code, String title, String description, String icon, String unit, int target,
                              int progress, boolean earned, Instant earnedAt) {

    public static AchievementView of(Achievement achievement, int progress, Instant earnedAt) {
        return new AchievementView(achievement.code(), achievement.title(), achievement.description(),
                achievement.icon(), achievement.unit(), achievement.target(),
                Math.min(progress, achievement.target()), earnedAt != null, earnedAt);
    }
}
