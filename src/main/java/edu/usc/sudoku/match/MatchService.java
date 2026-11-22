package edu.usc.sudoku.match;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.atomic.AtomicLong;

import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import edu.usc.sudoku.account.GuestRepository;
import edu.usc.sudoku.account.UserRepository;
import edu.usc.sudoku.achievement.AchievementService;
import edu.usc.sudoku.achievement.AchievementView;
import edu.usc.sudoku.player.GuestPlayer;
import edu.usc.sudoku.player.Player;
import edu.usc.sudoku.player.RegisteredPlayer;
import edu.usc.sudoku.puzzle.Difficulty;
import edu.usc.sudoku.puzzle.PuzzlePool;
import edu.usc.sudoku.puzzle.SudokuPuzzle;
import edu.usc.sudoku.rating.EloRatingService;
import edu.usc.sudoku.rating.LevelInfo;
import edu.usc.sudoku.rating.LevelService;
import edu.usc.sudoku.rating.LevelService.MatchOutcome;

/**
 * Starts games and records their results. Recording a result is one database transaction: the
 * match row, both players' ratings (ranked only), XP and achievements are all saved or none are.
 */
@Service
public class MatchService implements MatchFactory, MatchRecorder {

    private final MatchRepository matches;
    private final UserRepository users;
    private final GuestRepository guests;
    private final AchievementService achievements;
    private final PuzzlePool puzzles;
    private final MatchRegistry registry;
    private final PlayerNotifier notifier;
    private final ExecutorService gameThreads;
    private final MatchTimings timings;
    private final TransactionTemplate transactions;
    private final Clock clock;
    private final AtomicLong practiceIds = new AtomicLong();

    public MatchService(MatchRepository matches, UserRepository users, GuestRepository guests,
                        AchievementService achievements, PuzzlePool puzzles, MatchRegistry registry,
                        PlayerNotifier notifier, ExecutorService gameThreads, MatchTimings timings,
                        TransactionTemplate transactions, Clock clock) {
        this.matches = matches;
        this.users = users;
        this.guests = guests;
        this.achievements = achievements;
        this.puzzles = puzzles;
        this.registry = registry;
        this.notifier = notifier;
        this.gameThreads = gameThreads;
        this.timings = timings;
        this.transactions = transactions;
        this.clock = clock;
    }

    // ------------------------------------------------------------------ MatchFactory

    @Override
    public CompetitiveMatch createMatch(Player first, Player second, GameMode mode, Difficulty difficulty) {
        SudokuPuzzle puzzle = puzzles.take(difficulty); // both players get this same puzzle
        boolean ranked = mode == GameMode.RANKED;
        long id = matches.insertMatch(mode, difficulty, first, second, puzzle,
                ranked ? first.getEloRating() : null, ranked ? second.getEloRating() : null,
                LocalDateTime.now(clock));
        CompetitiveMatch match = new CompetitiveMatch(Long.toString(id), mode, puzzle, first, second, timings,
                notifier, this, gameThreads, clock);
        if (!registry.register(match, first.getPlayerID(), second.getPlayerID())) {
            matches.cancel(id, LocalDateTime.now(clock));
            throw new IllegalStateException("One of the players is already in a game.");
        }
        match.setOnClose(() -> registry.unregister(match));
        return match;
    }

    @Override
    public void start(CompetitiveMatch match) {
        gameThreads.execute(match);
    }

    /** Starts a solo practice puzzle on its own thread. */
    public PracticeSession startPractice(Player player, Difficulty difficulty) {
        SudokuPuzzle puzzle = puzzles.take(difficulty);
        PracticeSession session = new PracticeSession("practice-" + practiceIds.incrementAndGet(), player, puzzle,
                timings, notifier, this, gameThreads, clock);
        if (!registry.register(session, player.getPlayerID())) {
            throw new IllegalStateException("You're already in a game.");
        }
        session.setOnClose(() -> registry.unregister(session));
        gameThreads.execute(session);
        return session;
    }

    // ------------------------------------------------------------------ MatchRecorder

    @Override
    public void matchStarted(CompetitiveMatch match) {
        matches.markStarted(Long.parseLong(match.getMatchID()), toUtc(match.getStartTime()));
    }

    @Override
    public Map<String, PlayerOutcome> recordResult(CompetitiveMatch match, MatchResult result) {
        Map<String, PlayerOutcome> outcomes = transactions.execute(status -> recordInTransaction(match, result));
        if (outcomes != null && !outcomes.isEmpty() && match.getMode() == GameMode.RANKED && !result.isNoContest()) {
            // Committed: tell every connected client to refresh this leaderboard.
            notifier.broadcast(Msg.of("leaderboard.updated").with("difficulty", match.getDifficulty().id()));
        }
        return outcomes == null ? Map.of() : outcomes;
    }

    private Map<String, PlayerOutcome> recordInTransaction(CompetitiveMatch match, MatchResult result) {
        long matchId = Long.parseLong(match.getMatchID());
        Difficulty difficulty = match.getDifficulty();
        Player p1 = match.getPlayer1();
        Player p2 = match.getPlayer2();
        Integer winnerSlot = result.isDraw() ? null : result.getWinner().equals(p1) ? 1 : 2;
        Long winnerUserId = winnerSlot == null ? null : userId(winnerSlot == 1 ? p1 : p2);
        MatchOutcome outcome1 = outcomeFor(p1, result);
        MatchOutcome outcome2 = outcomeFor(p2, result);
        int xp1 = LevelService.matchXp(difficulty, outcome1);
        int xp2 = LevelService.matchXp(difficulty, outcome2);

        int recorded = matches.complete(matchId, new MatchRepository.Completion(
                result.getReason() == EndReason.ABANDONED ? "abandoned" : "completed",
                winnerUserId, winnerSlot, result.getReason().id(),
                match.getGame1().getBoardSnapshot(), match.getGame2().getBoardSnapshot(),
                match.getGame1().getMistakes(), match.getGame2().getMistakes(),
                xp1, xp2, result.getCompletionTime(), LocalDateTime.now(clock)));
        if (recorded == 0) {
            return Map.of(); // already recorded: a duplicate delivery changes nothing
        }

        Integer before1 = null;
        Integer after1 = null;
        Integer before2 = null;
        Integer after2 = null;
        if (match.getMode() == GameMode.RANKED && !result.isNoContest()
                && p1 instanceof RegisteredPlayer r1 && p2 instanceof RegisteredPlayer r2) {
            Map<Long, Integer> current = users.lockRatings(difficulty, r1.getUserId(), r2.getUserId());
            before1 = current.get(r1.getUserId());
            before2 = current.get(r2.getUserId());
            int change1;
            if (result.isDraw()) {
                change1 = EloRatingService.getDrawRatingChange(before1, before2);
            } else if (winnerSlot == 1) {
                change1 = EloRatingService.getWinnerRatingChange(before1, before2);
            } else {
                change1 = EloRatingService.getLoserRatingChange(before2, before1);
            }
            after1 = EloRatingService.clamp(before1 + change1);
            after2 = EloRatingService.clamp(before2 - change1);
            users.setRating(r1.getUserId(), difficulty, after1);
            users.setRating(r2.getUserId(), difficulty, after2);
            matches.setRatings(matchId, before1, after1, before2, after2);
        }

        Map<String, PlayerOutcome> outcomes = new HashMap<>();
        outcomes.put(p1.getPlayerID(), finishFor(p1, verdict(p1, result), before1, after1, xp1));
        outcomes.put(p2.getPlayerID(), finishFor(p2, verdict(p2, result), before2, after2, xp2));
        return outcomes;
    }

    @Override
    public PlayerOutcome recordPractice(PracticeSession session, long durationMillis) {
        return transactions.execute(status -> {
            Player player = session.getPlayer();
            SudokuPuzzle puzzle = session.getPuzzle();
            int xp = LevelService.practiceXp(puzzle.getDifficulty());
            LocalDateTime now = LocalDateTime.now(clock);
            matches.insertPractice(player, puzzle, session.getGame().getBoardSnapshot(),
                    session.getGame().getMistakes(), xp, durationMillis, now.minusNanos(durationMillis * 1_000_000), now);
            return finishFor(player, "solved", null, null, xp);
        });
    }

    /** Adds XP and checks achievements for one participant. */
    private PlayerOutcome finishFor(Player player, String verdict, Integer before, Integer after, int xp) {
        LevelInfo level;
        List<AchievementView> unlocked = List.of();
        if (player instanceof RegisteredPlayer registered) {
            users.addXp(registered.getUserId(), xp);
            level = LevelService.levelFor(users.getXp(registered.getUserId()));
            unlocked = achievements.evaluate(registered.getUserId());
        } else {
            GuestPlayer guest = (GuestPlayer) player;
            guests.addXp(guest.getGuestKey(), xp);
            level = LevelService.levelFor(guests.getXp(guest.getGuestKey()));
        }
        return new PlayerOutcome(verdict, before, after, xp, level, unlocked);
    }

    private static MatchOutcome outcomeFor(Player player, MatchResult result) {
        if (result.isNoContest()) {
            return MatchOutcome.QUIT;
        }
        if (result.isDraw()) {
            return MatchOutcome.DRAW;
        }
        if (result.getWinner().equals(player)) {
            return MatchOutcome.WIN;
        }
        EndReason reason = result.getReason();
        return reason == EndReason.FORFEIT || reason == EndReason.ABANDONED ? MatchOutcome.QUIT : MatchOutcome.LOSS;
    }

    private static String verdict(Player player, MatchResult result) {
        if (result.isNoContest()) {
            return "no_contest";
        }
        if (result.isDraw()) {
            return "draw";
        }
        return result.getWinner().equals(player) ? "win" : "loss";
    }

    private static Long userId(Player player) {
        return player instanceof RegisteredPlayer registered ? registered.getUserId() : null;
    }

    private static LocalDateTime toUtc(long epochMillis) {
        return LocalDateTime.ofInstant(Instant.ofEpochMilli(epochMillis), ZoneOffset.UTC);
    }
}
