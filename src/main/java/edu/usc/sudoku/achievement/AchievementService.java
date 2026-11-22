package edu.usc.sudoku.achievement;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Service;

import edu.usc.sudoku.account.UserAccount;
import edu.usc.sudoku.account.UserRepository;
import edu.usc.sudoku.match.MatchRepository;
import edu.usc.sudoku.web.ApiException;

/** Computes statistics and awards achievements when a player reaches them. */
@Service
public class AchievementService {

    private final AchievementRepository achievements;
    private final MatchRepository matches;
    private final UserRepository users;
    private final Clock clock;
    private final ZoneId zone = ZoneId.systemDefault();

    public AchievementService(AchievementRepository achievements, MatchRepository matches, UserRepository users,
                              Clock clock) {
        this.achievements = achievements;
        this.matches = matches;
        this.users = users;
        this.clock = clock;
    }

    public PlayerStats stats(long userId) {
        UserAccount account = users.findById(userId).orElseThrow(() -> ApiException.notFound("Player not found."));
        return PlayerStats.from(matches.gamesForUser(userId), account.bestRating(), zone, LocalDate.now(clock.withZone(zone)));
    }

    /** Every achievement with the player's progress, earned ones first. */
    public List<AchievementView> list(long userId) {
        PlayerStats stats = stats(userId);
        Map<String, Instant> earned = achievements.earned(userId);
        List<AchievementView> views = new ArrayList<>();
        for (Achievement achievement : Achievement.values()) {
            views.add(AchievementView.of(achievement, achievement.progress(stats), earned.get(achievement.code())));
        }
        views.sort((a, b) -> Boolean.compare(b.earned(), a.earned()));
        return views;
    }

    /**
     * Awards every achievement the player has newly reached. Safe to call repeatedly: each
     * achievement is recorded at most once.
     *
     * @return the achievements unlocked by this call
     */
    public List<AchievementView> evaluate(long userId) {
        PlayerStats stats = stats(userId);
        Map<String, Instant> earned = achievements.earned(userId);
        LocalDateTime now = LocalDateTime.now(clock);
        List<AchievementView> unlocked = new ArrayList<>();
        for (Achievement achievement : Achievement.values()) {
            if (!earned.containsKey(achievement.code()) && achievement.isReached(stats)
                    && achievements.award(userId, achievement.code(), now)) {
                unlocked.add(AchievementView.of(achievement, achievement.progress(stats), clock.instant()));
            }
        }
        return unlocked;
    }

    /**
     * Grants a specific achievement (idempotent).
     *
     * @return {@code true} if it was newly granted, {@code false} if the player already had it
     */
    public boolean award(long userId, String code) {
        Achievement achievement = Achievement.fromCode(code)
                .orElseThrow(() -> ApiException.badRequest("achievement", "Unknown achievement \"" + code + "\"."));
        return achievements.award(userId, achievement.code(), LocalDateTime.now(clock));
    }
}
