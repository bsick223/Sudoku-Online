package edu.usc.sudoku.achievement;

import java.util.Optional;

/** Milestones players can earn. Each is earned once and kept on the profile. */
public enum Achievement {
    FIRST_WIN("first_win", "First Victory", "Win your first match.", "trophy", 1, "win"),
    FLAWLESS("flawless", "Flawless", "Win a match without a single mistake.", "sparkle", 1, "flawless win"),
    FAST_AND_FOCUSED("fast_and_focused", "Fast & Focused", "Win 10 matches in under 4 minutes.", "timer", 10,
            "fast wins"),
    EXPERT_SOLVER("expert_solver", "Expert Solver", "Win 4 matches on hard.", "brain", 4, "hard wins"),
    DAILY_STREAK("daily_streak", "Daily Streak", "Complete a puzzle 5 days in a row.", "flame", 5,
            "consecutive days"),
    RISING_STAR("rising_star", "Rising Star", "Reach a competitive rating of 1500.", "star", 1500, "rating"),
    CENTURION("centurion", "100 Wins", "Win 100 competitive matches.", "medal", 100, "wins"),
    PERFECT_MONTH("perfect_month", "Perfect Month", "Complete a puzzle on 30 consecutive days.", "calendar", 30,
            "consecutive days");

    private final String code;
    private final String title;
    private final String description;
    private final String icon;
    private final int target;
    private final String unit;

    Achievement(String code, String title, String description, String icon, int target, String unit) {
        this.code = code;
        this.title = title;
        this.description = description;
        this.icon = icon;
        this.target = target;
        this.unit = unit;
    }

    /** How far the player is toward this achievement. */
    public int progress(PlayerStats stats) {
        return switch (this) {
            case FIRST_WIN, CENTURION -> stats.wins();
            case FLAWLESS -> stats.flawlessWins();
            case FAST_AND_FOCUSED -> stats.fastWins();
            case EXPERT_SOLVER -> stats.hardWins();
            case DAILY_STREAK, PERFECT_MONTH -> stats.longestStreak();
            case RISING_STAR -> stats.maxRating();
        };
    }

    public boolean isReached(PlayerStats stats) {
        return progress(stats) >= target;
    }

    public static Optional<Achievement> fromCode(String code) {
        for (Achievement achievement : values()) {
            if (achievement.code.equals(code)) {
                return Optional.of(achievement);
            }
        }
        return Optional.empty();
    }

    public String code() {
        return code;
    }

    public String title() {
        return title;
    }

    public String description() {
        return description;
    }

    public String icon() {
        return icon;
    }

    public int target() {
        return target;
    }

    public String unit() {
        return unit;
    }
}
