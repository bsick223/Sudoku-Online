package edu.usc.sudoku.account;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Service;

import edu.usc.sudoku.achievement.AchievementService;
import edu.usc.sudoku.achievement.AchievementView;
import edu.usc.sudoku.achievement.PlayerStats;
import edu.usc.sudoku.leaderboard.LeaderBoard;
import edu.usc.sudoku.match.GameMode;
import edu.usc.sudoku.match.MatchRepository;
import edu.usc.sudoku.match.MatchRepository.HistoryFilter;
import edu.usc.sudoku.match.MatchRepository.HistoryRow;
import edu.usc.sudoku.puzzle.Difficulty;
import edu.usc.sudoku.rating.LevelService;
import edu.usc.sudoku.web.ApiException;

/** Builds the JSON views of a player's profile, history and standings. */
@Service
public class ProfileService {

    public static final int MAX_HISTORY_PAGE = 50;

    private final UserRepository users;
    private final AccountService accounts;
    private final AchievementService achievements;
    private final LeaderBoard leaderboard;
    private final MatchRepository matches;
    private final Clock clock;

    public ProfileService(UserRepository users, AccountService accounts, AchievementService achievements,
                          LeaderBoard leaderboard, MatchRepository matches, Clock clock) {
        this.users = users;
        this.accounts = accounts;
        this.achievements = achievements;
        this.leaderboard = leaderboard;
        this.matches = matches;
        this.clock = clock;
    }

    public UserAccount account(long userId) {
        return users.findById(userId).orElseThrow(() -> ApiException.notFound("Player not found."));
    }

    /** The signed-in player's own summary: identity, preferences, level and ratings. Never the password. */
    public Map<String, Object> sessionUser(UserAccount account) {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("userId", account.id());
        view.put("username", account.username());
        view.put("displayName", account.displayName());
        view.put("email", account.email());
        view.put("avatar", account.avatar());
        view.put("preferences", preferences(account));
        view.put("level", LevelService.levelFor(account.xp()));
        view.put("ratings", Map.of("easy", account.ratingEasy(), "medium", account.ratingMedium(),
                "hard", account.ratingHard()));
        view.put("createdAt", account.createdAt());
        return view;
    }

    public Map<String, Object> preferences(UserAccount account) {
        Map<String, Object> prefs = new LinkedHashMap<>();
        prefs.put("theme", account.theme());
        prefs.put("accent", account.accent());
        prefs.put("keybindPreset", account.keybindPreset());
        prefs.put("keybinds", accounts.keybinds(account));
        prefs.put("timerEnabled", account.timerEnabled());
        return prefs;
    }

    /** Everything on the profile overview tab. */
    public Map<String, Object> overview(long userId) {
        UserAccount account = account(userId);
        Map<String, Object> view = sessionUser(account);
        PlayerStats stats = achievements.stats(userId);
        view.put("stats", statsView(stats));
        view.put("standings", standings(account));
        view.put("recentGames", matches.history(userId, new HistoryFilter(null, null, null, null), 3, 0));
        List<AchievementView> all = achievements.list(userId);
        view.put("achievements", Map.of(
                "earned", all.stream().filter(AchievementView::earned).count(),
                "total", all.size(),
                "highlights", all.stream().limit(3).toList()));
        return view;
    }

    /** What anyone may see about a player: no email, no preferences. */
    public Map<String, Object> publicProfile(long userId) {
        UserAccount account = account(userId);
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("userId", account.id());
        view.put("username", account.username());
        view.put("displayName", account.displayName());
        view.put("avatar", account.avatar());
        view.put("level", LevelService.levelFor(account.xp()));
        view.put("standings", standings(account));
        view.put("stats", statsView(achievements.stats(userId)));
        return view;
    }

    public Map<String, Object> history(long userId, String result, String period, String mode, String difficulty,
                                       int page, int size) {
        String resultFilter = switch (result == null ? "all" : result) {
            case "all" -> null;
            case "wins", "losses" -> result;
            default -> throw ApiException.badRequest("result", "Filter by all, wins, or losses.");
        };
        LocalDateTime since = switch (period == null ? "all" : period) {
            case "all" -> null;
            case "7d" -> LocalDateTime.now(clock).minus(Duration.ofDays(7));
            case "30d" -> LocalDateTime.now(clock).minus(Duration.ofDays(30));
            default -> throw ApiException.badRequest("period", "Choose all time, 7 days, or 30 days.");
        };
        GameMode modeFilter = mode == null || mode.equals("all") ? null : GameMode.fromId(mode);
        Difficulty difficultyFilter = difficulty == null || difficulty.equals("all") ? null : Difficulty.fromId(difficulty);
        int pageSize = Math.max(1, Math.min(MAX_HISTORY_PAGE, size));
        int pageNumber = Math.max(0, page);
        HistoryFilter filter = new HistoryFilter(resultFilter, modeFilter, difficultyFilter, since);
        long total = matches.countHistory(userId, filter);
        List<HistoryRow> rows = matches.history(userId, filter, pageSize, pageNumber * pageSize);
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("page", pageNumber);
        view.put("size", pageSize);
        view.put("total", total);
        view.put("pages", (total + pageSize - 1) / pageSize);
        view.put("rows", rows);
        view.put("stats", statsView(achievements.stats(userId)));
        return view;
    }

    public List<AchievementView> achievementList(long userId) {
        return achievements.list(userId);
    }

    private Map<String, Object> standings(UserAccount account) {
        Map<String, Object> standings = new LinkedHashMap<>();
        int players = leaderboard.playerCount();
        for (Difficulty difficulty : Difficulty.values()) {
            standings.put(difficulty.id(), Map.of(
                    "rating", account.rating(difficulty),
                    "position", leaderboard.getPlayerRank(account.id(), difficulty),
                    "players", players));
        }
        return standings;
    }

    private static Map<String, Object> statsView(PlayerStats stats) {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("games", stats.games());
        view.put("wins", stats.wins());
        view.put("losses", stats.losses());
        view.put("draws", stats.draws());
        view.put("winRate", stats.winRate());
        view.put("practiceSolved", stats.practiceSolved());
        view.put("currentStreak", stats.currentStreak());
        view.put("longestStreak", stats.longestStreak());
        view.put("bestSolveMs", stats.bestSolveMillis());
        return view;
    }
}
